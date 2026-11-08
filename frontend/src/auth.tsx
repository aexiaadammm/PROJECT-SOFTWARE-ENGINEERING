import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { ApiError, fetchMe, login as apiLogin, setAuthToken, type Role } from './api';

/** Rolul ales la intrare. Ocupantul nu are token (intră fără cont); pompierul și adminul au. */
export interface Session {
  role: Role;
  token: string | null;
}

export const ROLE_LABEL: Record<Role, string> = {
  OCCUPANT: 'Ocupant',
  FIREFIGHTER: 'Pompier',
  ADMIN: 'Administrator',
};

/** Prima pagină a fiecărui rol. */
export const HOME: Record<Role, string> = {
  OCCUPANT: '/harta',
  FIREFIGHTER: '/dispecerat',
  ADMIN: '/harta',
};

const STORAGE_KEY = 'fireevac.session';

interface AuthValue {
  session: Session | null;
  /** Ocupantul: fără cod, fără apel la server. */
  enterAsOccupant: () => void;
  /** Pompier / admin: verifică codul la backend; aruncă ApiError cu mesajul lui dacă e greșit. */
  login: (role: Exclude<Role, 'OCCUPANT'>, code: string) => Promise<void>;
  logout: () => void;
}

const AuthContext = createContext<AuthValue>({
  session: null,
  enterAsOccupant: () => {},
  login: async () => {},
  logout: () => {},
});

function load(): Session | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const s = JSON.parse(raw) as Session;
    return s && s.role in ROLE_LABEL ? s : null;
  } catch {
    return null;
  }
}

function save(s: Session | null) {
  try {
    if (s) localStorage.setItem(STORAGE_KEY, JSON.stringify(s));
    else localStorage.removeItem(STORAGE_KEY);
  } catch {
    /* fără localStorage (ex. mod privat): rolul ține doar până la reîncărcare */
  }
}

export function AuthProvider({ children, initial }: { children: ReactNode; initial?: Session | null }) {
  const [session, setSession] = useState<Session | null>(() => (initial !== undefined ? initial : load()));
  // Tokenul trebuie să fie în api.ts înainte ca paginile să facă primele cereri.
  setAuthToken(session?.token ?? null);

  const update = useCallback((s: Session | null) => {
    setAuthToken(s?.token ?? null);
    save(s);
    setSession(s);
  }, []);

  // Un token vechi (expirat sau semnat cu alte coduri) → înapoi la alegerea rolului.
  useEffect(() => {
    if (!session?.token) return;
    const ctrl = new AbortController();
    fetchMe(ctrl.signal)
      .then((me) => {
        if (me.role !== session.role) update(null);
      })
      .catch((e) => {
        if (e instanceof ApiError && (e.status === 401 || e.status === 403)) update(null);
      });
    return () => ctrl.abort();
    // Doar la pornire și când se schimbă tokenul.
  }, [session?.token]); // eslint-disable-line react-hooks/exhaustive-deps

  const value = useMemo<AuthValue>(
    () => ({
      session,
      enterAsOccupant: () => update({ role: 'OCCUPANT', token: null }),
      login: async (role, code) => {
        const s = await apiLogin(role, code);
        update({ role: s.role, token: s.token });
      },
      logout: () => update(null),
    }),
    [session, update],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthValue {
  return useContext(AuthContext);
}
