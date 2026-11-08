import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useRef, type ReactNode } from 'react';
import type { Role } from '../api';
import { ROLE_LABEL, useAuth } from '../auth';

/** Rolul curent, în colțul ecranului, cu „Schimbă rolul”. */
export function RoleBadge() {
  const { session, logout } = useAuth();
  const navigate = useNavigate();
  if (!session) return null;
  const staff = session.role !== 'OCCUPANT';
  return (
    <aside className={`role-badge role-badge--${session.role.toLowerCase()}`} aria-label="Rolul tău">
      <span className="role-badge__role">{ROLE_LABEL[session.role]}</span>
      {staff && (
        <Link to="/dispecerat" className="role-badge__link">
          Dispecerat
        </Link>
      )}
      {staff && (
        <Link to="/harta" className="role-badge__link">
          Hartă
        </Link>
      )}
      <button
        type="button"
        className="role-badge__change"
        onClick={() => {
          logout();
          navigate('/', { replace: true });
        }}
      >
        Schimbă rolul
      </button>
    </aside>
  );
}

/** Pagina cere un rol ales (și, opțional, unul din rolurile date); altfel trimite la ecranul de start. */
export function RequireRole({ roles, children }: { roles?: Role[]; children: ReactNode }) {
  const { session, logout } = useAuth();
  const location = useLocation();
  // „De unde a venit” contează doar pentru un link deschis fără rol. Dacă rolul a fost schimbat aici (insigna sau
  // butonul de mai jos), după noua alegere omul ajunge pe pagina obișnuită a rolului, nu înapoi aici.
  const hadSession = useRef(session !== null);
  if (!session) {
    return hadSession.current ? (
      <Navigate to="/" replace />
    ) : (
      <Navigate to="/" replace state={{ from: location.pathname + location.search }} />
    );
  }
  if (roles && !roles.includes(session.role)) {
    return (
      <main className="page">
        <h1>Nu ai acces aici</h1>
        <p className="muted">
          Pagina e pentru {roles.map((r) => ROLE_LABEL[r]).join(' sau ')}; tu ai intrat ca {ROLE_LABEL[session.role]}.
        </p>
        <button type="button" className="btn btn--primary" onClick={logout}>
          Schimbă rolul
        </button>
      </main>
    );
  }
  return <>{children}</>;
}
