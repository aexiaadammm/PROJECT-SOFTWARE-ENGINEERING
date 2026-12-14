import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import {
  errorMessage,
  fetchBlocked,
  fetchBuilding,
  fetchFireState,
  fetchFloor,
  fetchRoomAreas,
  fetchRoute,
  resetFire,
  startFire,
  stopFire,
  type BlockedRooms,
  type Building,
  type EvacRoute,
  type FireState,
  type FloorPlan,
  type FloorSummary,
  type Point,
  type Room,
  type RouteStart,
} from '../api';
import FloorPlanPreview from '../components/FloorPlanPreview';
import OccupantActions from '../components/OccupantActions';
import RouteSteps from '../components/RouteSteps';
import { useAuth } from '../auth';
import { subscribeTopics, type SocketStatus } from '../fireSocket';
import {
  blockedOnOldRoute,
  fireKey,
  indexAreas,
  isFireState,
  nearestFire,
  roomAt,
  roomsAlong,
  routeChanged,
  type AreaIndex,
} from '../fireGeo';

/** Cât stă ruta veche pe plan (estompându-se) după ce focul a schimbat drumul. */
export const OLD_ROUTE_MS = 2500;
/** Câte evenimente de la detectoare se arată în panoul de simulare. */
const EVENT_LOG_SIZE = 6;

/** Alerta mare de deasupra planului, când focul schimbă drumul. */
interface RouteAlert {
  kind: 'danger' | 'info';
  title: string;
  detail: string;
}

const names = (list: string[]) => list.join(', ');

/** Evenimentele noi primele, fără dubluri (aceeași stare vine și din răspunsul REST, și pe WebSocket). */
function addEvents(cur: FireState['new_events'], incoming: FireState['new_events']) {
  const seen = new Set(cur.map((e) => e.id));
  return [...incoming.filter((e) => !seen.has(e.id)).reverse(), ...cur].slice(0, EVENT_LOG_SIZE);
}

const STATE_LABEL = { SMOKE: 'fum', HEAT: 'căldură', FIRE: 'foc' } as const;

function formatTime(iso: string): string {
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleTimeString('ro-RO', { hour12: false });
}

/**
 * Textul alertei când ruta s-a schimbat din cauza focului (sau a resetării simulării). null = doar o ajustare
 * (aceeași ieșire, nicio cameră atinsă pe drumul vechi): ruta se actualizează pe plan, fără alertă.
 */
export function changedRouteAlert(
  old: EvacRoute,
  next: EvacRoute,
  fire: FireState | null,
  areas: AreaIndex,
  reported: BlockedRooms | null = null,
): RouteAlert | null {
  const detail = `Noua rută: ${next.exit.label} — ${Math.round(next.length_m)} m. Urmează linia verde.`;
  const anyFire = (fire?.rooms ?? []).some((r) => r.state !== 'CLEAR');
  const blocked = blockedOnOldRoute(old, fire, areas);
  if (blocked.names.length > 0 && blocked.level === 'FIRE') {
    return { kind: 'danger', title: `Drum schimbat — focul a blocat ${names(blocked.names)}`, detail };
  }
  if (blocked.names.length > 0) {
    return { kind: 'danger', title: `Drum schimbat — fum pe drumul vechi (${names(blocked.names)})`, detail };
  }
  // Drum blocat raportat de alți ocupanți pe drumul vechi (fără camera de start).
  const startRoomId = old.points.length > 0 ? roomAt(areas, old.points[0]) : null;
  const along = new Set(roomsAlong(areas, old.points).filter((id) => id !== startRoomId));
  const reportedOnRoute = (reported?.rooms ?? []).filter((r) => along.has(r.room_id)).map((r) => r.room_name);
  if (reportedOnRoute.length > 0) {
    return {
      kind: 'danger',
      title: `Drum schimbat — alți ocupanți au raportat drum blocat în ${names(reportedOnRoute)}`,
      detail: `${detail} Raportul nu e confirmat încă de pompieri.`,
    };
  }
  if (!anyFire && (reported?.rooms ?? []).length === 0) {
    return { kind: 'info', title: 'Drum actualizat — simularea a fost oprită și resetată', detail };
  }
  if (old.exit.id === next.exit.id) return null;
  const startRoom = fire?.rooms.find((r) => r.id === startRoomId && r.state !== 'CLEAR');
  if (startRoom) {
    return { kind: 'danger', title: `Drum schimbat — focul e chiar în camera ta (${startRoom.name})`, detail };
  }
  return { kind: 'danger', title: `Drum schimbat — focul a blocat drumul spre ${old.exit.label}`, detail };
}

function lostRouteAlert(old: EvacRoute, fire: FireState | null, areas: AreaIndex, message: string): RouteAlert {
  const blocked = blockedOnOldRoute(old, fire, areas);
  const what = blocked.names.length > 0 ? names(blocked.names) : `drumul spre ${old.exit.label}`;
  return { kind: 'danger', title: `Nu mai există drum sigur — focul a blocat ${what}`, detail: message };
}

/** Punctul de plecare ales: camera (din listă sau click lângă etichetă) sau un punct oarecare. */
interface Pick {
  start: RouteStart;
  point: Point;
}

/** Camerele ordonate alfabetic; numele care se repetă (ex. „BIROU”) primesc un număr. */
export function roomOptions(rooms: Room[]): { id: number; label: string }[] {
  const sorted = [...rooms].sort(
    (a, b) => a.name.localeCompare(b.name, 'ro') || b.pos[1] - a.pos[1] || a.pos[0] - b.pos[0],
  );
  const total = new Map<string, number>();
  for (const r of sorted) total.set(r.name, (total.get(r.name) ?? 0) + 1);
  const seen = new Map<string, number>();
  return sorted.map((r) => {
    const n = (seen.get(r.name) ?? 0) + 1;
    seen.set(r.name, n);
    return { id: r.id, label: (total.get(r.name) ?? 0) > 1 ? `${r.name} ${n}` : r.name };
  });
}

function floorLabel(f: FloorSummary): string {
  if (f.level === 0) return 'Parter';
  if (f.level < 0) return `Subsol ${-f.level}`;
  return `Etaj ${f.level}`;
}

/** Etajul implicit: parterul, dacă există; altfel primul din listă. */
function defaultFloor(floors: FloorSummary[]): FloorSummary | undefined {
  return floors.find((f) => f.level === 0) ?? floors[0];
}

export default function BuildingPage() {
  // Panoul de simulare e doar pentru administrator (și backend-ul îl permite doar lui).
  const role = useAuth().session?.role ?? 'OCCUPANT';
  const isAdmin = role === 'ADMIN';
  const { id = '' } = useParams();
  const [params, setParams] = useSearchParams();
  const [building, setBuilding] = useState<Building | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [plan, setPlan] = useState<FloorPlan | null>(null);
  const [planError, setPlanError] = useState<string | null>(null);
  const [pick, setPick] = useState<Pick | null>(null);
  const [route, setRoute] = useState<EvacRoute | null>(null);
  const [routeError, setRouteError] = useState<string | null>(null);
  const [routeLoading, setRouteLoading] = useState(false);
  const [previousRoute, setPreviousRoute] = useState<EvacRoute | null>(null);
  const [alert, setAlert] = useState<RouteAlert | null>(null);
  const [areas, setAreas] = useState<AreaIndex>(() => new Map());
  const [fire, setFire] = useState<FireState | null>(null);
  const [socket, setSocket] = useState<SocketStatus>('connecting');
  const [events, setEvents] = useState<FireState['new_events']>([]);
  const [simBusy, setSimBusy] = useState(false);
  const [simError, setSimError] = useState<string | null>(null);
  const [blocked, setBlocked] = useState<BlockedRooms | null>(null);

  useEffect(() => {
    const ctrl = new AbortController();
    setBuilding(null);
    setError(null);
    fetchBuilding(id, ctrl.signal)
      .then(setBuilding)
      .catch((e) => {
        if (e.name !== 'AbortError') setError(errorMessage(e));
      });
    return () => ctrl.abort();
  }, [id]);

  const floors = [...(building?.floors ?? [])].sort((a, b) => a.level - b.level);
  const requested = Number(params.get('floor'));
  const selected = floors.find((f) => f.id === requested) ?? defaultFloor(floors);
  const selectedId = selected?.id;

  useEffect(() => {
    if (selectedId === undefined) return;
    const ctrl = new AbortController();
    setPlan(null);
    setPlanError(null);
    setPick(null);
    fetchFloor(selectedId, ctrl.signal)
      .then(setPlan)
      .catch((e) => {
        if (e.name !== 'AbortError') setPlanError(errorMessage(e));
      });
    return () => ctrl.abort();
  }, [selectedId]);

  // Suprafețele camerelor și starea focului: la fiecare etaj nou.
  useEffect(() => {
    if (selectedId === undefined) return;
    const ctrl = new AbortController();
    setAreas(new Map());
    setFire(null);
    setEvents([]);
    setSimError(null);
    setBlocked(null);
    fetchBlocked(selectedId, ctrl.signal)
      .then((b) => {
        if (b && Array.isArray(b.rooms)) setBlocked((cur) => cur ?? b);
      })
      .catch(() => {
        /* fără rapoarte */
      });
    fetchRoomAreas(selectedId, ctrl.signal)
      .then((a) => setAreas(indexAreas(a)))
      .catch(() => {
        /* fără suprafețe, camerele se colorează ca discuri în jurul etichetei */
      });
    fetchFireState(selectedId, ctrl.signal)
      .then((s) => {
        if (isFireState(s)) setFire((cur) => cur ?? s);
      })
      .catch(() => {
        /* backend vechi sau oprit: planul merge și fără simulare */
      });
    return () => ctrl.abort();
  }, [selectedId]);

  // Actualizări live: focul (/topic/floor/{id}) și holurile raportate ca blocate (/topic/floor/{id}/reports).
  useEffect(() => {
    if (selectedId === undefined) return;
    const fireTopic = `/topic/floor/${selectedId}`;
    const reportsTopic = `${fireTopic}/reports`;
    return subscribeTopics(
      [fireTopic, reportsTopic],
      (destination, body) => {
        if (destination === reportsTopic) {
          const b = body as BlockedRooms;
          if (b && b.floor_id === selectedId && Array.isArray(b.rooms)) setBlocked(b);
          return;
        }
        if (!isFireState(body) || body.floor_id !== selectedId) return;
        const s = body;
        setFire(s);
        if (s.status === 'NONE') setEvents([]);
        else if (s.new_events.length > 0) setEvents((cur) => addEvents(cur, s.new_events));
      },
      setSocket,
    );
  }, [selectedId]);

  const fk = fireKey(fire);
  // Ruta se recalculează și când se schimbă holurile raportate ca blocate (de alți ocupanți).
  const bk = (blocked?.rooms ?? []).map((r) => `${r.room_id}:${r.reports}`).join(',');
  const blockedRef = useRef<BlockedRooms | null>(blocked);
  blockedRef.current = blocked;
  const lastRequest = useRef<{ pick: Pick; floor: number } | null>(null);
  const routeRef = useRef<EvacRoute | null>(null);
  const fireRef = useRef<FireState | null>(null);
  const areasRef = useRef<AreaIndex>(areas);
  routeRef.current = route;
  fireRef.current = fire;
  areasRef.current = areas;

  // Ruta: la fiecare cameră / punct ales și din nou când focul își schimbă starea.
  useEffect(() => {
    if (!pick || selectedId === undefined) {
      lastRequest.current = null;
      setRoute(null);
      setRouteError(null);
      setRouteLoading(false);
      setPreviousRoute(null);
      setAlert(null);
      return;
    }
    const userChange = lastRequest.current?.pick !== pick || lastRequest.current?.floor !== selectedId;
    lastRequest.current = { pick, floor: selectedId };
    const old = userChange ? null : routeRef.current;
    if (userChange) {
      setRoute(null);
      setRouteError(null);
      setPreviousRoute(null);
      setAlert(null);
      setRouteLoading(true);
    }
    const ctrl = new AbortController();
    fetchRoute(selectedId, pick.start, ctrl.signal)
      .then((r) => {
        if (old && routeChanged(old, r)) {
          setPreviousRoute(old);
          setAlert(changedRouteAlert(old, r, fireRef.current, areasRef.current, blockedRef.current));
        }
        setRoute(r);
        setRouteError(null);
        setRouteLoading(false);
      })
      .catch((e) => {
        if (e.name === 'AbortError') return;
        if (old) {
          setPreviousRoute(null);
          setAlert(lostRouteAlert(old, fireRef.current, areasRef.current, errorMessage(e)));
        }
        setRoute(null);
        setRouteError(errorMessage(e));
        setRouteLoading(false);
      });
    return () => ctrl.abort();
  }, [pick, selectedId, fk, bk]);

  // Ruta veche se estompează, apoi dispare.
  useEffect(() => {
    if (!previousRoute) return;
    const t = setTimeout(() => setPreviousRoute(null), OLD_ROUTE_MS);
    return () => clearTimeout(t);
  }, [previousRoute]);

  const rooms = useMemo(() => roomOptions(plan?.rooms ?? []), [plan]);
  const selectedRoomId = pick && 'roomId' in pick.start ? pick.start.roomId : null;

  function selectFloor(floorId: number) {
    setParams({ floor: String(floorId) }, { replace: true });
  }

  function selectRoom(roomId: number) {
    const room = plan?.rooms.find((r) => r.id === roomId);
    if (room) setPick({ start: { roomId }, point: room.pos });
  }

  function pickOnPlan(p: Point, room: Room | null) {
    setPick(room ? { start: { roomId: room.id }, point: room.pos } : { start: { x: p[0], y: p[1] }, point: p });
  }

  const roomLabel = selectedRoomId !== null ? rooms.find((r) => r.id === selectedRoomId)?.label : null;
  const here = route?.start ?? pick?.point ?? null;
  const closestFire = here ? nearestFire(fire, areas, here) : null;
  const status = fire?.status ?? 'NONE';

  async function simulate(action: () => Promise<FireState>) {
    setSimBusy(true);
    setSimError(null);
    try {
      const s = await action();
      setFire(s);
      if (s.status === 'NONE') setEvents([]);
      else if (s.new_events.length > 0) setEvents((cur) => addEvents(cur, s.new_events));
    } catch (e) {
      setSimError(errorMessage(e));
    } finally {
      setSimBusy(false);
    }
  }

  return (
    <main className="page">
      <nav>
        <Link className="back-link" to="/harta">
          <span aria-hidden="true">←</span> Hartă
        </Link>
      </nav>

      {error && (
        <p className="notice" role="alert">
          {error}
        </p>
      )}
      {!building && !error && <p className="muted">Se încarcă…</p>}

      {building && (
        <>
          <header className="page-header">
            <h1>{building.name}</h1>
            <p className="muted">
              {building.latitude.toFixed(4)}, {building.longitude.toFixed(4)}
            </p>
          </header>

          {floors.length === 0 ? (
            <p className="muted">Clădirea nu are încă etaje importate.</p>
          ) : (
            <div className="building-grid">
              <section className="card" aria-labelledby="floors-heading">
                <h2 id="floors-heading">Etaje</h2>
                <label className="field">
                  <span>Etajul în care te afli</span>
                  <select value={selectedId} onChange={(e) => selectFloor(Number(e.target.value))}>
                    {floors.map((f) => (
                      <option key={f.id} value={f.id}>
                        {floorLabel(f)}
                        {f.title ? ` — ${f.title}` : ''}
                      </option>
                    ))}
                  </select>
                </label>
                <ul className="floor-list">
                  {floors.map((f) => (
                    <li key={f.id}>
                      <button
                        type="button"
                        className="floor-item"
                        aria-pressed={f.id === selectedId}
                        onClick={() => selectFloor(f.id)}
                      >
                        <span className="floor-item__level">{floorLabel(f)}</span>
                        <span className="muted">
                          {f.width_m && f.height_m ? `${Math.round(f.width_m)} × ${Math.round(f.height_m)} m` : ''}
                        </span>
                      </button>
                    </li>
                  ))}
                </ul>

                {plan && rooms.length > 0 && (
                  <label className="field field--room">
                    <span>Camera în care te afli</span>
                    <select
                      value={selectedRoomId ?? ''}
                      onChange={(e) => e.target.value && selectRoom(Number(e.target.value))}
                    >
                      <option value="">— alege camera sau apasă pe plan —</option>
                      {rooms.map((r) => (
                        <option key={r.id} value={r.id}>
                          {r.label}
                        </option>
                      ))}
                    </select>
                  </label>
                )}

                {plan && (
                  // Pentru toți: dacă legătura cade, alertele de foc nu mai vin în timp real.
                  <p className={`sim__socket sim__socket--${socket}`}>
                    {socket === 'live' && 'Actualizări live'}
                    {socket === 'connecting' && 'Se conectează la actualizările live…'}
                    {socket === 'offline' && 'Fără actualizări live — reîncerc…'}
                  </p>
                )}

                {plan && isAdmin && (
                  <section className="sim" aria-labelledby="sim-heading">
                    <h2 id="sim-heading">Simulare</h2>
                    <p className="muted sim__note">Demo: focul și detectoarele sunt simulate, nu sunt date reale.</p>
                    <p className="sim__status" data-testid="sim-status">
                      {status === 'NONE' && 'Niciun incendiu pe acest etaj.'}
                      {status === 'RUNNING' &&
                        `Incendiu în desfășurare · pasul ${fire!.step}${fire!.step_seconds ? ` · la fiecare ${fire!.step_seconds} s` : ''}`}
                      {status === 'STOPPED' && `Oprit la pasul ${fire!.step} · camerele rămân afectate`}
                    </p>
                    <div className="sim__buttons">
                      <button
                        type="button"
                        className="btn btn--fire"
                        disabled={simBusy || selectedRoomId === null || status === 'RUNNING'}
                        onClick={() => simulate(() => startFire(selectedId!, selectedRoomId!))}
                      >
                        Pornește foc în camera aleasă
                      </button>
                      <button
                        type="button"
                        className="btn"
                        disabled={simBusy || status !== 'RUNNING'}
                        onClick={() => simulate(() => stopFire(selectedId!))}
                      >
                        Oprește
                      </button>
                      <button
                        type="button"
                        className="btn"
                        disabled={simBusy || status === 'NONE'}
                        onClick={() => simulate(() => resetFire(selectedId!))}
                      >
                        Resetează
                      </button>
                    </div>
                    {selectedRoomId === null && status !== 'RUNNING' && (
                      <p className="muted sim__hint">Alege întâi o cameră din listă (sau apasă lângă numele ei pe plan).</p>
                    )}
                    {simError && (
                      <p className="notice" role="alert">
                        {simError}
                      </p>
                    )}
                    {events.length > 0 && (
                      <ol className="sim__events" aria-label="Evenimente de la detectoare">
                        {events.map((e) => (
                          <li key={e.id}>
                            <time dateTime={e.at}>{formatTime(e.at)}</time>{' '}
                            <span className={`sim__event sim__event--${e.type.toLowerCase()}`}>{STATE_LABEL[e.type]}</span>{' '}
                            în {e.room_name}
                            {e.detector_id === null ? ' (fără detector)' : ''}
                          </li>
                        ))}
                      </ol>
                    )}
                  </section>
                )}
              </section>

              <section className="card card--plan" aria-labelledby="plan-heading" aria-busy={!plan && !planError}>
                <h2 id="plan-heading">
                  {selected ? floorLabel(selected) : ''}
                  {selected?.title ? <span className="muted"> · {selected.title}</span> : null}
                </h2>
                {planError && (
                  <p className="notice" role="alert">
                    {planError}
                  </p>
                )}
                {!plan && !planError && <p className="muted">Se încarcă planul…</p>}
                {plan && (
                  <>
                    <dl className="stats">
                      <div className="stat stat--exit">
                        <dt>Ieșiri</dt>
                        <dd>{plan.exits.length}</dd>
                      </div>
                      <div className="stat">
                        <dt>Scări</dt>
                        <dd>{plan.stairs.length}</dd>
                      </div>
                      <div className="stat">
                        <dt>Camere</dt>
                        <dd>{plan.rooms.length}</dd>
                      </div>
                      <div className="stat">
                        <dt>Uși</dt>
                        <dd>{plan.doors.length}</dd>
                      </div>
                    </dl>
                    {alert && (
                      <div className={`route-alert route-alert--${alert.kind}`} role="alert">
                        <p className="route-alert__title">{alert.title}</p>
                        <p className="route-alert__detail">{alert.detail}</p>
                        <button type="button" className="btn route-alert__close" onClick={() => setAlert(null)}>
                          Am înțeles
                        </button>
                      </div>
                    )}
                    <div className="route-status" role="status" aria-live="polite" aria-label="Ruta de evacuare">
                      {!pick && <span className="muted">Alege camera din listă sau apasă pe plan unde te afli.</span>}
                      {routeLoading && <span className="muted">Se calculează ruta…</span>}
                      {route && (
                        <p className="route-result">
                          <span className="route-result__exit">
                            {route.exit.label} — {Math.round(route.length_m)} m
                          </span>
                          <span className="muted">
                            {roomLabel ? ` din ${roomLabel}` : ' din punctul ales'} · urmează linia verde
                          </span>
                        </p>
                      )}
                      {routeError && <p className="notice">{routeError}</p>}
                      {closestFire && (
                        <p className="fire-distance" data-testid="fire-distance">
                          {closestFire.distM < 0.5
                            ? `Focul e chiar lângă tine (${closestFire.name}) — ieși imediat!`
                            : `Cel mai apropiat foc: ${Math.round(closestFire.distM)} m în linie dreaptă (${closestFire.name})`}
                        </p>
                      )}
                    </div>
                    <FloorPlanPreview
                      plan={plan}
                      route={route}
                      previousRoute={previousRoute}
                      start={pick?.point ?? null}
                      fire={fire}
                      areas={areas}
                      blocked={(blocked?.rooms ?? []).map((r) => r.room_id)}
                      onPick={pickOnPlan}
                    />
                    {route?.steps && <RouteSteps steps={route.steps} />}
                  </>
                )}
              </section>
            </div>
          )}
        </>
      )}
      {/* Ocupantul: butoanele mari, mereu vizibile cât timp e un incendiu pe etaj. */}
      {plan && role === 'OCCUPANT' && status !== 'NONE' && selectedId !== undefined && (
        <OccupantActions
          floorId={selectedId}
          start={pick?.start ?? null}
          placeLabel={pick ? (roomLabel ?? 'punctul ales pe plan') : null}
        />
      )}
    </main>
  );
}
