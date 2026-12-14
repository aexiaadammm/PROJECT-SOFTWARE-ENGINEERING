import { forwardRef, useImperativeHandle, type ReactNode } from 'react';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import App from './App';
import { AuthProvider, type Session } from './auth';
import { building } from './test/fixtures';

// Harta Leaflet nu se poate desena în jsdom. Obiectul hărții e același la fiecare randare (MapPage îl ține în state).
const mapApi = vi.hoisted(() => ({ flyTo: vi.fn(), setView: vi.fn(), fitBounds: vi.fn(), invalidateSize: vi.fn() }));
vi.mock('react-leaflet', () => ({
  MapContainer: forwardRef(function MapContainer({ children }: { children: ReactNode }, ref) {
    useImperativeHandle(ref, () => mapApi);
    return <div data-testid="map">{children}</div>;
  }),
  TileLayer: () => null,
  Marker: ({ title }: { title: string }) => <span data-testid="marker">{title}</span>,
  CircleMarker: () => null,
}));

/** Backend fals: login cu codurile „cod-pompier” / „cod-admin” (codurile reale sunt doar în backend). */
let calls: { url: string; init?: RequestInit }[];

beforeEach(() => {
  calls = [];
  localStorage.clear();
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
      const auth = (init?.headers as Record<string, string> | undefined)?.Authorization;
      if (url.endsWith('/api/auth/login')) {
        const { role, code } = JSON.parse(String(init!.body));
        const ok = (role === 'FIREFIGHTER' && code === 'cod-pompier') || (role === 'ADMIN' && code === 'cod-admin');
        return ok
          ? json({ role, label: role, token: `tok-${role}`, expires_at: '2026-11-09T00:00:00Z' })
          : json({ status: 401, detail: `Cod greșit pentru ${role === 'ADMIN' ? 'Administrator' : 'Pompier'}.` }, 401);
      }
      if (url.endsWith('/api/auth/me')) {
        const role = auth?.replace('Bearer tok-', '');
        return role ? json({ role, label: role, token: null, expires_at: null }) : json({ status: 401 }, 401);
      }
      if (url.endsWith('/api/dispatch/overview')) {
        return auth
          ? json({ at: '2026-11-08T10:00:00Z', fires: [] })
          : json({ status: 401, detail: 'Intră cu un cod.' }, 401);
      }
      if (url.endsWith('/api/buildings')) return json([building]);
      return json({ detail: 'nu există' }, 404);
    }),
  );
});

function renderApp(url = '/', initial?: Session | null) {
  return render(
    <AuthProvider initial={initial}>
      <MemoryRouter initialEntries={[url]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>
        <App />
      </MemoryRouter>
    </AuthProvider>,
  );
}

const badge = () => screen.getByRole('complementary', { name: 'Rolul tău' });

describe('alegerea rolului', () => {
  it('ecranul de start are cele trei roluri', () => {
    renderApp();

    expect(screen.getByRole('heading', { name: 'Cine ești?' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Sunt în clădire/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Pompier/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Administrator/ })).toBeInTheDocument();
    expect(screen.queryByRole('complementary', { name: 'Rolul tău' })).not.toBeInTheDocument();
  });

  it('ocupantul intră fără cod, direct pe hartă, și rolul apare în colț', async () => {
    renderApp();

    await userEvent.click(screen.getByRole('button', { name: /Sunt în clădire/ }));

    expect(await screen.findByTestId('map')).toBeInTheDocument();
    expect(within(badge()).getByText('Ocupant')).toBeInTheDocument();
    expect(within(badge()).queryByRole('link', { name: 'Dispecerat' })).not.toBeInTheDocument();
    expect(calls.some((c) => c.url.includes('/api/auth/login'))).toBe(false);
    expect(JSON.parse(localStorage.getItem('fireevac.session')!)).toEqual({ role: 'OCCUPANT', token: null });
  });

  it('pompierul intră cu codul și ajunge în dispecerat, cu tokenul trimis la backend', async () => {
    renderApp();
    await userEvent.click(screen.getByRole('button', { name: /Pompier/ }));

    await userEvent.type(screen.getByLabelText('Codul de pompier'), 'cod-pompier');
    await userEvent.click(screen.getByRole('button', { name: 'Intră' }));

    expect(await screen.findByRole('heading', { name: 'Dispecerat' })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: 'Persoane care au nevoie de ajutor' })).toBeInTheDocument();
    await vi.waitFor(() => expect(calls.some((c) => c.url.endsWith('/api/dispatch/overview'))).toBe(true));
    const overview = calls.find((c) => c.url.endsWith('/api/dispatch/overview'))!;
    expect((overview.init!.headers as Record<string, string>).Authorization).toBe('Bearer tok-FIREFIGHTER');
    expect(within(badge()).getByText('Pompier')).toBeInTheDocument();
  });

  it('codul greșit e respins cu mesajul backend-ului', async () => {
    renderApp();
    await userEvent.click(screen.getByRole('button', { name: /Administrator/ }));

    await userEvent.type(screen.getByLabelText('Codul de administrator'), 'nu-stiu');
    await userEvent.click(screen.getByRole('button', { name: 'Intră' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Cod greșit pentru Administrator.');
    expect(screen.getByRole('heading', { name: 'Cine ești?' })).toBeInTheDocument();
    expect(localStorage.getItem('fireevac.session')).toBeNull();
  });

  it('„Schimbă rolul” întoarce la ecranul de start', async () => {
    renderApp('/harta', { role: 'ADMIN', token: 'tok-ADMIN' });
    expect(within(badge()).getByText('Administrator')).toBeInTheDocument();
    expect(within(badge()).getByRole('link', { name: 'Dispecerat' })).toBeInTheDocument();

    await userEvent.click(within(badge()).getByRole('button', { name: 'Schimbă rolul' }));

    expect(await screen.findByRole('heading', { name: 'Cine ești?' })).toBeInTheDocument();
    expect(localStorage.getItem('fireevac.session')).toBeNull();
  });

  it('după „Schimbă rolul” noul rol ajunge pe pagina lui, nu înapoi pe pagina veche', async () => {
    renderApp('/dispecerat', { role: 'FIREFIGHTER', token: 'tok-FIREFIGHTER' });
    await screen.findByRole('heading', { name: 'Dispecerat' });

    await userEvent.click(within(badge()).getByRole('button', { name: 'Schimbă rolul' }));
    await userEvent.click(await screen.findByRole('button', { name: /Sunt în clădire/ }));

    expect(await screen.findByTestId('map')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Nu ai acces aici' })).not.toBeInTheDocument();
  });

  it('ocupantul nu are acces la dispecerat', () => {
    renderApp('/dispecerat', { role: 'OCCUPANT', token: null });

    expect(screen.getByRole('heading', { name: 'Nu ai acces aici' })).toBeInTheDocument();
    expect(calls.some((c) => c.url.includes('/api/dispatch'))).toBe(false);
  });

  it('un link direct fără rol trece prin alegerea rolului și apoi revine la pagina cerută', async () => {
    renderApp('/dispecerat');
    expect(screen.getByRole('heading', { name: 'Cine ești?' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /Administrator/ }));
    await userEvent.type(screen.getByLabelText('Codul de administrator'), 'cod-admin');
    await userEvent.click(screen.getByRole('button', { name: 'Intră' }));

    expect(await screen.findByRole('heading', { name: 'Dispecerat' })).toBeInTheDocument();
  });

  it('rolul salvat se păstrează la reîncărcare, dar un token respins de backend îl șterge', async () => {
    localStorage.setItem('fireevac.session', JSON.stringify({ role: 'ADMIN', token: null }));
    const first = renderApp('/harta');
    expect(within(badge()).getByText('Administrator')).toBeInTheDocument();
    first.unmount();

    // Token pe care backend-ul nu-l mai acceptă (ex. codurile s-au schimbat).
    localStorage.setItem('fireevac.session', JSON.stringify({ role: 'FIREFIGHTER', token: 'expirat' }));
    vi.mocked(fetch).mockImplementation(async (input: RequestInfo | URL) =>
      String(input).endsWith('/api/auth/me')
        ? new Response(JSON.stringify({ status: 401, detail: 'expirat' }), { status: 401 })
        : new Response(JSON.stringify([building]), { status: 200 }),
    );
    renderApp('/harta');

    expect(await screen.findByRole('heading', { name: 'Cine ești?' })).toBeInTheDocument();
  });
});
