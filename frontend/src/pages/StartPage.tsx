import { useState, type FormEvent } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router-dom';
import { errorMessage, type Role } from '../api';
import { HOME, ROLE_LABEL, useAuth } from '../auth';

type CodeRole = Exclude<Role, 'OCCUPANT'>;

const OPTIONS: { role: Role; title: string; text: string }[] = [
  { role: 'OCCUPANT', title: 'Sunt în clădire', text: 'Alegi clădirea, etajul și camera; vezi drumul spre ieșire și alertele.' },
  { role: 'FIREFIGHTER', title: 'Pompier', text: 'Dispeceratul: unde arde și camerele cu oameni. Intri cu codul de pompier.' },
  { role: 'ADMIN', title: 'Administrator', text: 'Simularea incendiului și, mai târziu, incidentele. Intri cu codul de admin.' },
];

/** Pagina de unde a fost trimis omul la alegerea rolului (ex. un link direct la o clădire). */
function useReturnTo(): string | null {
  const from = (useLocation().state as { from?: string } | null)?.from;
  return from && from !== '/' ? from : null;
}

/** Ecranul de start: alegerea rolului. */
export default function StartPage() {
  const { session, enterAsOccupant, login } = useAuth();
  const navigate = useNavigate();
  const returnTo = useReturnTo();
  const [asking, setAsking] = useState<CodeRole | null>(null);
  const [code, setCode] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  if (session) return <Navigate to={returnTo ?? HOME[session.role]} replace />;

  function choose(role: Role) {
    setError(null);
    if (role === 'OCCUPANT') {
      enterAsOccupant();
      navigate(returnTo ?? HOME.OCCUPANT, { replace: true });
      return;
    }
    setAsking(role);
    setCode('');
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!asking || !code.trim()) return;
    setBusy(true);
    setError(null);
    try {
      await login(asking, code.trim());
      navigate(returnTo ?? HOME[asking], { replace: true });
    } catch (err) {
      setError(errorMessage(err));
      setBusy(false);
    }
  }

  return (
    <main className="page start">
      <header className="start__header">
        <h1>FireEvac</h1>
        <p className="muted">Evacuare în caz de incendiu · demo (focul și senzorii sunt simulați)</p>
      </header>
      <h2 className="start__question">Cine ești?</h2>
      <ul className="start__options">
        {OPTIONS.map((o) => (
          <li key={o.role}>
            <button
              type="button"
              className={`role-option role-option--${o.role.toLowerCase()}`}
              aria-pressed={asking === o.role}
              onClick={() => choose(o.role)}
            >
              <span className="role-option__title">{o.title}</span>
              <span className="role-option__text">{o.text}</span>
            </button>
          </li>
        ))}
      </ul>

      {asking && (
        <form className="card start__code" onSubmit={submit} aria-label={`Cod ${ROLE_LABEL[asking]}`}>
          <label className="field">
            <span>Codul de {ROLE_LABEL[asking].toLowerCase()}</span>
            <input
              type="password"
              autoComplete="off"
              autoFocus
              value={code}
              onChange={(e) => setCode(e.target.value)}
            />
          </label>
          {error && (
            <p className="notice" role="alert">
              {error}
            </p>
          )}
          <div className="start__actions">
            <button type="submit" className="btn btn--primary" disabled={busy || !code.trim()}>
              {busy ? 'Se verifică…' : 'Intră'}
            </button>
            <button type="button" className="btn" onClick={() => setAsking(null)}>
              Renunță
            </button>
          </div>
        </form>
      )}
    </main>
  );
}
