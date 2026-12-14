import { useEffect, useMemo, useState } from 'react';
import {
  ApiError,
  errorMessage,
  fetchBuildingOccupants,
  fetchBuildings,
  fetchDispatchOverview,
  fetchFireState,
  fetchFloor,
  fetchIncidentEvents,
  fetchIncidents,
  fetchRescueRoute,
  fetchRoomAreas,
  type BlockedRooms,
  type Building,
  type DispatchOverview,
  type EntryKind,
  type FireEventRecord,
  type FireState,
  type FloorPlan,
  type HelpReason,
  type Incident,
  type OccupantsUpdate,
  type Point,
  type RescueRoute,
} from '../api';
import { useAuth } from '../auth';
import FloorPlanPreview, { type PlanPerson } from '../components/FloorPlanPreview';
import { subscribeTopics, type SocketStatus } from '../fireSocket';
import {
  fireKey,
  indexAreas,
  indexNeighbours,
  isFireState,
  replayFireState,
  replayLevels,
  sortEmergencies,
  spreadArrows,
  type AreaIndex,
  type Neighbours,
} from '../fireGeo';

/** Cât de des se reîmprospătează lista incendiilor active (toate etajele). */
export const DISPATCH_REFRESH_MS = 5000;
/** Cât de des se actualizează „de cât timp”. */
const CLOCK_MS = 15000;

const REASON_LABEL: Record<HelpReason, string> = {
  TRAPPED: 'blocat',
  INJURED: 'rănit',
  REDUCED_MOBILITY: 'mobilitate redusă',
  SMOKE_IN_ROOM: 'fum în cameră',
};
const STATE_LABEL = { SMOKE: 'fum', HEAT: 'căldură', FIRE: 'foc' } as const;

/** De unde vine fiecare informație de pe ecran. */
export type SourceKind = 'detector' | 'report' | 'prediction' | 'computed';
const SOURCE_LABEL: Record<SourceKind, string> = {
  detector: 'detector (simulat)',
  report: 'raport ocupant (neconfirmat)',
  prediction: 'predicție',
  computed: 'calculat',
};

export function Source({ kind }: { kind: SourceKind }) {
  return <span className={`source source--${kind}`}>{SOURCE_LABEL[kind]}</span>;
}

const clock = (iso: string) => new Date(iso).toLocaleTimeString('ro-RO', { hour12: false });

/** „de 45 s”, „de 3 min”, „de 1 h 5 min”. */
export function ago(iso: string, now: number): string {
  const s = Math.max(0, Math.round((now - new Date(iso).getTime()) / 1000));
  if (s < 60) return `de ${s} s`;
  const m = Math.floor(s / 60);
  if (m < 60) return `de ${m} min`;
  return `de ${Math.floor(m / 60)} h ${m % 60} min`;
}

function authError(e: unknown) {
  return e instanceof ApiError && (e.status === 401 || e.status === 403)
    ? `${e.message} Apasă „Schimbă rolul” și intră din nou.`
    : errorMessage(e);
}

function floorName(level: number) {
  if (level === 0) return 'Parter';
  return level < 0 ? `Subsol ${-level}` : `Etaj ${level}`;
}

/**
 * Dispeceratul pompierilor: planul etajului cu focul live (sau în replay), direcția de extindere, ocupanții și ruta
 * de intervenție până la persoana aleasă. Totul e marcat cu sursa: detector (simulat), raport ocupant (neconfirmat),
 * predicție.
 */
export default function DispatchPage() {
  const token = useAuth().session?.token ?? null;
  const [overview, setOverview] = useState<DispatchOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [buildings, setBuildings] = useState<Building[]>([]);
  const [buildingId, setBuildingId] = useState<number | null>(null);
  const [floorId, setFloorId] = useState<number | null>(null);
  const [occupants, setOccupants] = useState<Record<number, OccupantsUpdate>>({});
  const [plan, setPlan] = useState<FloorPlan | null>(null);
  const [areas, setAreas] = useState<AreaIndex>(() => new Map());
  const [neighbours, setNeighbours] = useState<Neighbours>(() => new Map());
  const [liveFire, setLiveFire] = useState<FireState | null>(null);
  const [blocked, setBlocked] = useState<BlockedRooms | null>(null);
  const [socket, setSocket] = useState<SocketStatus>('connecting');
  const [entry, setEntry] = useState<string>('');
  const [selected, setSelected] = useState<string | null>(null);
  const [rescue, setRescue] = useState<RescueRoute | null>(null);
  const [rescueError, setRescueError] = useState<string | null>(null);
  const [incidents, setIncidents] = useState<Incident[]>([]);
  const [replay, setReplay] = useState<{ incident: Incident; events: FireEventRecord[]; step: number } | null>(null);
  const [now, setNow] = useState(() => Date.now());

  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), CLOCK_MS);
    return () => clearInterval(t);
  }, []);

  // Incendiile active de pe toate etajele.
  useEffect(() => {
    const ctrl = new AbortController();
    const load = () =>
      fetchDispatchOverview(ctrl.signal)
        .then((d) => {
          setOverview(d);
          setError(null);
        })
        .catch((e) => {
          if (e.name !== 'AbortError') setError(authError(e));
        });
    load();
    const t = setInterval(load, DISPATCH_REFRESH_MS);
    return () => {
      ctrl.abort();
      clearInterval(t);
    };
  }, []);

  // Clădirile și ocupanții lor (REST, apoi live pe /topic/building/{id}/occupants, cu tokenul pompierului).
  useEffect(() => {
    const ctrl = new AbortController();
    let stop: (() => void) | undefined;
    fetchBuildings(ctrl.signal)
      .then((list) => {
        setBuildings(list);
        setBuildingId((cur) => cur ?? list[0]?.id ?? null);
        list.forEach((b) =>
          fetchBuildingOccupants(b.id, ctrl.signal)
            .then((o) => setOccupants((cur) => ({ ...cur, [b.id]: cur[b.id] ?? o })))
            .catch(() => {
              /* eroarea de acces apare deja de la lista incendiilor */
            }),
        );
        if (list.length > 0 && token) {
          stop = subscribeTopics(
            list.map((b) => `/topic/building/${b.id}/occupants`),
            (_dest, body) => {
              const o = body as OccupantsUpdate;
              if (o && typeof o.building_id === 'number') setOccupants((cur) => ({ ...cur, [o.building_id]: o }));
            },
            undefined,
            { headers: { Authorization: `Bearer ${token}` } },
          );
        }
      })
      .catch((e) => {
        if (e.name !== 'AbortError') setError(authError(e));
      });
    return () => {
      ctrl.abort();
      stop?.();
    };
  }, [token]);

  const building = buildings.find((b) => b.id === buildingId) ?? null;
  const floors = useMemo(() => [...(building?.floors ?? [])].sort((a, b) => a.level - b.level), [building]);

  useEffect(() => {
    if (floors.length === 0) return;
    setFloorId((cur) => (cur !== null && floors.some((f) => f.id === cur) ? cur : (floors.find((f) => f.level === 0) ?? floors[0]).id));
  }, [floors]);

  // Planul etajului, camerele, focul și holurile blocate; apoi live pe /topic/floor/{id}(/reports).
  useEffect(() => {
    if (floorId === null) return;
    const ctrl = new AbortController();
    setPlan(null);
    setAreas(new Map());
    setNeighbours(new Map());
    setLiveFire(null);
    setBlocked(null);
    setRescue(null);
    setReplay(null);
    setIncidents([]);
    fetchFloor(floorId, ctrl.signal)
      .then((p) => {
        setPlan(p);
        const first = p.entrances[0]?.id !== undefined ? `ENTRANCE:${p.entrances[0].id}` : p.exits[0]?.id !== undefined ? `EXIT:${p.exits[0].id}` : '';
        setEntry(first);
      })
      .catch((e) => {
        if (e.name !== 'AbortError') setError(errorMessage(e));
      });
    fetchRoomAreas(floorId, ctrl.signal)
      .then((a) => {
        setAreas(indexAreas(a));
        setNeighbours(indexNeighbours(a));
      })
      .catch(() => {});
    fetchFireState(floorId, ctrl.signal)
      .then((s) => {
        if (isFireState(s)) setLiveFire((cur) => cur ?? s);
      })
      .catch(() => {});
    fetchIncidents(floorId, ctrl.signal)
      .then((list) => setIncidents(Array.isArray(list) ? list : []))
      .catch(() => {});
    const fireTopic = `/topic/floor/${floorId}`;
    const stop = subscribeTopics(
      [fireTopic, `${fireTopic}/reports`],
      (dest, body) => {
        if (dest === fireTopic) {
          if (isFireState(body) && body.floor_id === floorId) setLiveFire(body);
        } else {
          const b = body as BlockedRooms;
          if (b && b.floor_id === floorId && Array.isArray(b.rooms)) setBlocked(b);
        }
      },
      setSocket,
    );
    return () => {
      ctrl.abort();
      stop();
    };
  }, [floorId]);

  // Un incendiu nou pe etaj apare în lista pentru replay.
  const liveIncident = liveFire?.incident_id ?? null;
  useEffect(() => {
    if (floorId === null || liveIncident === null) return;
    const ctrl = new AbortController();
    fetchIncidents(floorId, ctrl.signal)
      .then((list) => setIncidents(Array.isArray(list) ? list : []))
      .catch(() => {});
    return () => ctrl.abort();
  }, [floorId, liveIncident]);

  const shownFire = useMemo(() => {
    if (!replay || !plan) return liveFire;
    return replayFireState(
      { floor_id: plan.id, rooms: plan.rooms },
      replayLevels(replay.events, replay.step),
      neighbours,
      replay.step,
    );
  }, [replay, plan, liveFire, neighbours]);

  const positions = useMemo(() => new Map((plan?.rooms ?? []).map((r) => [r.id, r.pos])), [plan]);
  const arrows = useMemo(() => {
    const levels = new Map((shownFire?.rooms ?? []).filter((r) => r.state !== 'CLEAR').map((r) => [r.id, r.state]));
    return spreadArrows(levels, neighbours, positions);
  }, [shownFire, neighbours, positions]);

  const buildingOccupants = buildingId !== null ? occupants[buildingId] : undefined;
  const people = buildingOccupants?.occupants ?? [];
  const emergencies = useMemo(
    () => sortEmergencies(people.filter((p) => p.status === 'NEED_HELP'), liveFire, areas),
    [people, liveFire, areas],
  );
  const selectedPerson = people.find((p) => p.session_tag === selected) ?? null;

  // Ruta de intervenție până la persoana aleasă: din nou când se schimbă focul, holurile blocate sau intrarea.
  const fk = fireKey(liveFire);
  const bk = (blocked?.rooms ?? []).map((r) => `${r.room_id}:${r.reports}`).join(',');
  const targetKey = selectedPerson?.pos ? `${selectedPerson.floor_id}:${selectedPerson.pos.join(',')}` : '';
  useEffect(() => {
    setRescueError(null);
    if (!selectedPerson?.pos || selectedPerson.floor_id !== floorId || !entry || floorId === null) {
      setRescue(null);
      return;
    }
    const [kind, id] = entry.split(':');
    const ctrl = new AbortController();
    fetchRescueRoute(floorId, kind as EntryKind, Number(id), selectedPerson.pos as Point, ctrl.signal)
      .then(setRescue)
      .catch((e) => {
        if (e.name === 'AbortError') return;
        setRescue(null);
        setRescueError(errorMessage(e));
      });
    return () => ctrl.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [targetKey, entry, floorId, fk, bk]);

  function choosePerson(tag: string) {
    const p = people.find((x) => x.session_tag === tag);
    setSelected(tag);
    if (p?.floor_id && p.floor_id !== floorId) setFloorId(p.floor_id);
  }

  async function startReplay(incidentId: number) {
    const incident = incidents.find((i) => i.id === incidentId);
    if (!incident) return;
    try {
      const events = await fetchIncidentEvents(incidentId);
      const last = events.reduce((m, e) => Math.max(m, e.step), 0);
      setReplay({ incident, events, step: last });
    } catch (e) {
      setError(errorMessage(e));
    }
  }

  const maxStep = replay ? replay.events.reduce((m, e) => Math.max(m, e.step), 0) : 0;
  const stepTime = replay ? replay.events.find((e) => e.step === replay.step)?.at : undefined;
  const planPeople: PlanPerson[] = replay
    ? []
    : people
        .filter((p) => p.floor_id === floorId && p.pos)
        .map((p) => ({
          id: p.session_tag,
          pos: p.pos as Point,
          status: p.status,
          label: `${p.status === 'NEED_HELP' ? 'Cere ajutor' : p.status === 'SAFE' ? 'În siguranță' : 'Stare necunoscută'} · ${p.room_name ?? 'loc pe plan'} · #${p.session_tag}`,
        }));
  const burning = (shownFire?.rooms ?? []).filter((r) => r.state !== 'CLEAR');
  const predicted = (shownFire?.rooms ?? []).filter((r) => r.predicted);
  const entryOptions = [
    ...(plan?.entrances ?? []).filter((e) => e.id !== undefined).map((e, i) => ({ value: `ENTRANCE:${e.id}`, label: `Intrarea ${i + 1}${e.block ? ` (${e.block})` : ''}` })),
    ...(plan?.exits ?? []).filter((e) => e.id !== undefined).map((e, i) => ({ value: `EXIT:${e.id}`, label: `Ieșirea ${i + 1} (folosită ca intrare)` })),
  ];

  return (
    <main className="page dispatch">
      <header className="page-header">
        <h1>Dispecerat</h1>
        <p className="muted">
          Pentru pompieri · incendiul și detectoarele sunt simulate (demo); rapoartele ocupanților sunt neconfirmate.
        </p>
      </header>
      {error && (
        <p className="notice" role="alert">
          {error}
        </p>
      )}

      <section className="card" aria-labelledby="help-heading">
        <h2 id="help-heading">Persoane care au nevoie de ajutor</h2>
        {emergencies.length === 0 ? (
          <p className="muted">Nimeni nu a cerut ajutor{building ? ` în ${building.name}` : ''}.</p>
        ) : (
          <ol className="help-list">
            {emergencies.map((p) => {
              const roomState = liveFire && p.floor_id === liveFire.floor_id ? liveFire.rooms.find((r) => r.id === p.room_id)?.state : undefined;
              return (
                <li key={p.session_tag}>
                  <button
                    type="button"
                    className="help-item"
                    aria-pressed={selected === p.session_tag}
                    onClick={() => choosePerson(p.session_tag)}
                  >
                    <span className="help-item__room">{p.room_name ?? 'loc pe plan'}</span>
                    <span className="help-item__type">
                      {p.reasons.length > 0 ? p.reasons.map((r) => REASON_LABEL[r]).join(', ') : 'cere ajutor'}
                    </span>
                    <span className="help-item__since">{ago(p.since, now)}</span>
                    <Source kind="report" />
                    {roomState && roomState !== 'CLEAR' && (
                      <span className="help-item__danger">
                        camera: {STATE_LABEL[roomState]} <Source kind="detector" />
                      </span>
                    )}
                    {p.fireDistM !== null && (
                      <span className="help-item__dist">
                        la {Math.round(p.fireDistM)} m de foc <Source kind="detector" />
                      </span>
                    )}
                    <span className="muted help-item__floor">
                      {floors.find((f) => f.id === p.floor_id) ? floorName(floors.find((f) => f.id === p.floor_id)!.level) : ''} · #
                      {p.session_tag}
                    </span>
                  </button>
                </li>
              );
            })}
          </ol>
        )}
      </section>

      <div className="dispatch-grid">
        <section className="card dispatch-controls" aria-label="Clădire, etaj și intrare">
          <label className="field">
            <span>Clădirea</span>
            <select value={buildingId ?? ''} onChange={(e) => setBuildingId(Number(e.target.value))}>
              {buildings.map((b) => (
                <option key={b.id} value={b.id}>
                  {b.name}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span>Etajul</span>
            <select value={floorId ?? ''} onChange={(e) => setFloorId(Number(e.target.value))}>
              {floors.map((f) => (
                <option key={f.id} value={f.id}>
                  {floorName(f.level)}
                  {f.title ? ` — ${f.title}` : ''}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span>Intrarea echipei</span>
            <select value={entry} onChange={(e) => setEntry(e.target.value)}>
              {entryOptions.map((o) => (
                <option key={o.value} value={o.value}>
                  {o.label}
                </option>
              ))}
            </select>
          </label>
          <p className={`sim__socket sim__socket--${socket}`}>
            {socket === 'live' ? 'Actualizări live' : socket === 'connecting' ? 'Se conectează…' : 'Fără actualizări live — reîncerc…'}
          </p>

          {buildingOccupants && (
            <p>
              <strong>{buildingOccupants.emergencies.length}</strong> cer ajutor · <strong>{buildingOccupants.safe_count}</strong> în
              siguranță <Source kind="report" />
            </p>
          )}

          <h3>Pe acest etaj</h3>
          {burning.length === 0 ? (
            <p className="muted">Nicio cameră atinsă de foc.</p>
          ) : (
            <ul className="dispatch-list">
              {burning.map((r) => (
                <li key={r.id}>
                  {r.name}: {STATE_LABEL[r.state as keyof typeof STATE_LABEL]} <Source kind="detector" />
                </li>
              ))}
            </ul>
          )}
          {predicted.length > 0 && (
            <p>
              Urmează probabil: {predicted.map((r) => r.name).join(', ')} <Source kind="prediction" />
            </p>
          )}
          {(blocked?.rooms ?? []).length > 0 && (
            <p>
              Drum blocat raportat: {blocked!.rooms.map((r) => `${r.room_name} (${r.reports})`).join(', ')} <Source kind="report" />
            </p>
          )}

          <h3>Replay</h3>
          {incidents.length === 0 ? (
            <p className="muted">Niciun incendiu înregistrat pe acest etaj.</p>
          ) : (
            <label className="field">
              <span>Incendiul</span>
              <select
                value={replay?.incident.id ?? ''}
                onChange={(e) => (e.target.value ? startReplay(Number(e.target.value)) : setReplay(null))}
              >
                <option value="">— live —</option>
                {incidents.map((i) => (
                  <option key={i.id} value={i.id}>
                    #{i.id} · {i.origin_room} · {clock(i.started_at)}
                  </option>
                ))}
              </select>
            </label>
          )}
          {replay && (
            <div className="replay">
              <label className="field">
                <span>
                  Pasul {replay.step} din {maxStep}
                  {stepTime ? ` · ${clock(stepTime)}` : ''}
                </span>
                <input
                  type="range"
                  min={0}
                  max={maxStep}
                  step={1}
                  value={replay.step}
                  aria-label="Momentul din replay"
                  onChange={(e) => setReplay({ ...replay, step: Number(e.target.value) })}
                />
              </label>
              <button type="button" className="btn" onClick={() => setReplay(null)}>
                Înapoi la live
              </button>
            </div>
          )}
        </section>

        <section className="card card--plan" aria-label="Planul etajului">
          {replay && (
            <p className="replay-banner" role="status">
              Replay: incendiul #{replay.incident.id} (pornit în {replay.incident.origin_room}, {clock(replay.incident.started_at)}) ·
              pasul {replay.step} <Source kind="detector" /> · predicția e recalculată pentru acel moment
            </p>
          )}
          {selectedPerson && !replay && (
            <div className="rescue-status" role="status" aria-label="Ruta de intervenție">
              {rescue ? (
                <p>
                  <strong className="rescue-status__title">
                    {rescue.entry.label} → {selectedPerson.room_name ?? 'persoană'} — {Math.round(rescue.length_m)} m
                  </strong>{' '}
                  <span className="muted">ruta cea mai sigură, evitând focul</span> <Source kind="computed" />
                </p>
              ) : rescueError ? (
                <p className="notice">{rescueError}</p>
              ) : selectedPerson.floor_id !== floorId ? (
                <p className="muted">Persoana e pe alt etaj.</p>
              ) : !selectedPerson.pos ? (
                <p className="muted">Locul persoanei nu e cunoscut.</p>
              ) : (
                <p className="muted">Se calculează ruta de intervenție…</p>
              )}
            </div>
          )}
          {!plan && <p className="muted">Se încarcă planul…</p>}
          {plan && (
            <FloorPlanPreview
              plan={plan}
              fire={shownFire}
              areas={areas}
              blocked={replay ? [] : (blocked?.rooms ?? []).map((r) => r.room_id)}
              arrows={arrows}
              people={planPeople}
              selectedPerson={selected}
              onPersonClick={choosePerson}
              rescue={replay ? null : (rescue?.points ?? null)}
              showEntrances
              caption={false}
            />
          )}
          <p className="dispatch-legend">
            <span className="legend legend--fire" aria-hidden="true" /> fum / căldură / foc: <Source kind="detector" />
            <span className="legend legend--predicted" aria-hidden="true" /> zone prezise și săgeți: <Source kind="prediction" />
            <span className="legend legend--person-help" aria-hidden="true" /> cer ajutor
            <span className="legend legend--person-safe" aria-hidden="true" /> în siguranță
            <span className="legend legend--person-unknown" aria-hidden="true" /> necunoscut: <Source kind="report" />
            <span className="legend legend--rescue" aria-hidden="true" /> ruta de intervenție
          </p>
        </section>
      </div>

      {overview && overview.fires.length > 0 && (
        <section className="card" aria-labelledby="fires-heading">
          <h2 id="fires-heading">Incendii active (toate etajele)</h2>
          <ul className="dispatch-list">
            {overview.fires.map((f) => (
              <li key={f.floor_id}>
                <strong>Etajul #{f.floor_id}</strong> · {f.status === 'RUNNING' ? 'în desfășurare' : 'oprit'} · pasul {f.step} ·{' '}
                {f.affected_rooms} camere atinse
                {f.burning_rooms.length > 0 && <> · în flăcări: {f.burning_rooms.join(', ')}</>} <Source kind="detector" />
              </li>
            ))}
          </ul>
        </section>
      )}
    </main>
  );
}
