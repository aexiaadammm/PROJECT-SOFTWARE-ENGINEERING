import { useEffect, useMemo, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import {
  errorMessage,
  fetchBuilding,
  fetchFloor,
  fetchRoute,
  type Building,
  type EvacRoute,
  type FloorPlan,
  type FloorSummary,
  type Point,
  type Room,
  type RouteStart,
} from '../api';
import FloorPlanPreview from '../components/FloorPlanPreview';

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

  useEffect(() => {
    setRoute(null);
    setRouteError(null);
    if (!pick || selectedId === undefined) {
      setRouteLoading(false);
      return;
    }
    const ctrl = new AbortController();
    setRouteLoading(true);
    fetchRoute(selectedId, pick.start, ctrl.signal)
      .then((r) => {
        setRoute(r);
        setRouteLoading(false);
      })
      .catch((e) => {
        if (e.name === 'AbortError') return;
        setRouteError(errorMessage(e));
        setRouteLoading(false);
      });
    return () => ctrl.abort();
  }, [pick, selectedId]);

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

  return (
    <main className="page">
      <nav>
        <Link className="back-link" to="/">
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
                    </div>
                    <FloorPlanPreview plan={plan} route={route} start={pick?.point ?? null} onPick={pickOnPlan} />
                  </>
                )}
              </section>
            </div>
          )}
        </>
      )}
    </main>
  );
}
