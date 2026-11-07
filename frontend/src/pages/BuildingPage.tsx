import { useEffect, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { errorMessage, fetchBuilding, fetchFloor, type Building, type FloorPlan, type FloorSummary } from '../api';
import FloorPlanPreview from '../components/FloorPlanPreview';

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
    fetchFloor(selectedId, ctrl.signal)
      .then(setPlan)
      .catch((e) => {
        if (e.name !== 'AbortError') setPlanError(errorMessage(e));
      });
    return () => ctrl.abort();
  }, [selectedId]);

  function selectFloor(floorId: number) {
    setParams({ floor: String(floorId) }, { replace: true });
  }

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
                    <FloorPlanPreview plan={plan} />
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
