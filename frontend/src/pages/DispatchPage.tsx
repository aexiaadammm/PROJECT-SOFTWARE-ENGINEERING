import { useEffect, useState } from 'react';
import { ApiError, errorMessage, fetchDispatchOverview, type DispatchOverview } from '../api';

/** Cât de des se reîmprospătează lista (până vine varianta pe WebSocket, la pasul următor). */
export const DISPATCH_REFRESH_MS = 5000;

/** Dispeceratul pompierilor. Deocamdată: etajele cu incendiu simulat; se completează la pasul următor. */
export default function DispatchPage() {
  const [data, setData] = useState<DispatchOverview | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const ctrl = new AbortController();
    const load = () =>
      fetchDispatchOverview(ctrl.signal)
        .then((d) => {
          setData(d);
          setError(null);
        })
        .catch((e) => {
          if (e.name === 'AbortError') return;
          setError(
            e instanceof ApiError && (e.status === 401 || e.status === 403)
              ? `${e.message} Apasă „Schimbă rolul” și intră din nou.`
              : errorMessage(e),
          );
        });
    load();
    const t = setInterval(load, DISPATCH_REFRESH_MS);
    return () => {
      ctrl.abort();
      clearInterval(t);
    };
  }, []);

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
    </main>
  );
}
