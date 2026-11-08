import { useEffect, useState } from 'react';
import {
  ApiError,
  errorMessage,
  fetchBuildingOccupants,
  fetchBuildings,
  fetchDispatchOverview,
  type Building,
  type DispatchOverview,
  type HelpReason,
  type OccupantsUpdate,
  type ReportView,
} from '../api';
import { useAuth } from '../auth';
import { subscribeTopics } from '../fireSocket';

/** Cât de des se reîmprospătează lista incendiilor. */
export const DISPATCH_REFRESH_MS = 5000;

const REASON_LABEL: Record<HelpReason, string> = {
  TRAPPED: 'blocat',
  INJURED: 'rănit',
  REDUCED_MOBILITY: 'mobilitate redusă',
  SMOKE_IN_ROOM: 'fum în cameră',
};

const time = (iso: string) => new Date(iso).toLocaleTimeString('ro-RO', { hour12: false });

function place(r: ReportView) {
  return `${r.room_name ?? 'loc fără cameră'} (etajul #${r.floor_id})`;
}

function authError(e: unknown) {
  return e instanceof ApiError && (e.status === 401 || e.status === 403)
    ? `${e.message} Apasă „Schimbă rolul” și intră din nou.`
    : errorMessage(e);
}

/** Dispeceratul pompierilor: incendiile (simulate) și ocupanții care cer ajutor. Se completează la pasul următor. */
export default function DispatchPage() {
  const token = useAuth().session?.token ?? null;
  const [data, setData] = useState<DispatchOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [buildings, setBuildings] = useState<Building[]>([]);
  const [occupants, setOccupants] = useState<Record<number, OccupantsUpdate>>({});

  useEffect(() => {
    const ctrl = new AbortController();
    const load = () =>
      fetchDispatchOverview(ctrl.signal)
        .then((d) => {
          setData(d);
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

  // Ocupanții fiecărei clădiri: starea inițială prin REST, apoi live pe /topic/building/{id}/occupants.
  useEffect(() => {
    const ctrl = new AbortController();
    let stop: (() => void) | undefined;
    fetchBuildings(ctrl.signal)
      .then((list) => {
        setBuildings(list);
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

  return (
    <main className="page">
      <header className="page-header">
        <h1>Dispecerat</h1>
        <p className="muted">Pentru pompieri · incendiile sunt simulate (demo). Pagina se completează la pasul următor.</p>
      </header>
      {error && (
        <p className="notice" role="alert">
          {error}
        </p>
      )}
      {!data && !error && <p className="muted">Se încarcă…</p>}
      {data && (
        <section className="card" aria-labelledby="fires-heading">
          <h2 id="fires-heading">Incendii active</h2>
          {data.fires.length === 0 ? (
            <p className="muted">Niciun incendiu în desfășurare.</p>
          ) : (
            <ul className="dispatch-list">
              {data.fires.map((f) => (
                <li key={f.floor_id}>
                  <strong>Etajul #{f.floor_id}</strong> · {f.status === 'RUNNING' ? 'în desfășurare' : 'oprit'} · pasul{' '}
                  {f.step} · {f.affected_rooms} camere atinse
                  {f.burning_rooms.length > 0 && <> · în flăcări: {f.burning_rooms.join(', ')}</>}
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      {buildings.map((b) => {
        const o = occupants[b.id];
        if (!o) return null;
        return (
          <section key={b.id} className="card dispatch-building" aria-label={`Ocupanți — ${b.name}`}>
            <h2>Ocupanți — {b.name}</h2>
            <p>
              <strong>{o.emergencies.length}</strong> cer ajutor · <strong>{o.safe_count}</strong> în siguranță
              <span className="muted"> · rapoarte anonime, neconfirmate</span>
            </p>
            {o.emergencies.length > 0 && (
              <ul className="dispatch-list" aria-label="Cer ajutor">
                {o.emergencies.map((r) => (
                  <li key={r.id} className="dispatch-emergency">
                    <strong>{place(r)}</strong>
                    {r.reasons.length > 0 && <> · {r.reasons.map((x) => REASON_LABEL[x]).join(', ')}</>} · {time(r.at)}{' '}
                    <span className="muted">· #{r.session_tag}</span>
                  </li>
                ))}
              </ul>
            )}
            {o.hazards.length > 0 && (
              <ul className="dispatch-list" aria-label="Rapoarte de fum și drum blocat">
                {o.hazards.map((r) => (
                  <li key={r.id}>
                    {r.type === 'ROUTE_BLOCKED' ? 'Drum blocat' : 'Fum'} în {place(r)} · {time(r.at)}
                  </li>
                ))}
              </ul>
            )}
          </section>
        );
      })}
    </main>
  );
}
