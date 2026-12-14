import { act, fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import BuildingPage, { changedRouteAlert, roomOptions } from './BuildingPage';
import type { EvacRoute, FireState, Role } from '../api';
import { AuthProvider } from '../auth';
import { indexAreas } from '../fireGeo';
import { FakeWebSocket } from '../test/fakeWebSocket';
import {
  areasFloor10,
  building,
  fireState,
  floorPlan,
  mockFetch,
  routeFrom103ToExit2,
  routeFrom103ViaHol,
  routeFromHol,
  stepsFromHol,
} from '../test/fixtures';

function ShowLocation() {
  const loc = useLocation();
  return <output data-testid="location">{loc.pathname + loc.search}</output>;
}

/** Pagina clădirii, cu rolul dat (implicit ocupant, fără token). */
function renderPage(url = '/buildings/1', role: Role = 'OCCUPANT') {
  const token = role === 'OCCUPANT' ? null : `tok-${role.toLowerCase()}`;
  return render(
    <AuthProvider initial={{ role, token }}>
      <MemoryRouter initialEntries={[url]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>
        <Routes>
          <Route
            path="/buildings/:id"
            element={
              <>
                <BuildingPage />
                <ShowLocation />
              </>
            }
          />
        </Routes>
      </MemoryRouter>
    </AuthProvider>,
  );
}

const exitsCount = () => within(screen.getByText('Ieșiri').closest('div')!).getByRole('definition');

describe('BuildingPage', () => {
  beforeEach(() => {
    mockFetch({
      '/api/buildings/1': building,
      '/api/floors/10': floorPlan(10, 4),
      '/api/floors/20': floorPlan(20, 3),
    });
  });

  it('arată clădirea, lista de etaje ordonată și parterul selectat implicit', async () => {
    renderPage();

    expect(await screen.findByRole('heading', { name: 'Clădire demo A' })).toBeInTheDocument();
    const select = screen.getByRole('combobox', { name: 'Etajul în care te afli' });
    expect(within(select).getAllByRole('option').map((o) => o.textContent)).toEqual([
      'Parter — PLAN PARTER',
      'Etaj 1 — ETAJ 1',
    ]);
    expect(select).toHaveValue('10');
    expect(screen.getByRole('button', { name: /Parter/ })).toHaveAttribute('aria-pressed', 'true');
    expect(await screen.findByRole('img', { name: 'Planul etajului: 4 ieșiri' })).toBeInTheDocument();
    expect(exitsCount()).toHaveTextContent('4');
  });

  it('selectorul de etaj încarcă alt etaj și îl păstrează în URL', async () => {
    renderPage();
    const select = await screen.findByRole('combobox', { name: 'Etajul în care te afli' });

    await userEvent.selectOptions(select, '20');

    expect(await screen.findByRole('img', { name: 'Planul etajului: 3 ieșiri' })).toBeInTheDocument();
    expect(screen.getByTestId('location')).toHaveTextContent('/buildings/1?floor=20');
    expect(screen.getByRole('button', { name: /Etaj 1/ })).toHaveAttribute('aria-pressed', 'true');
  });

  it('click pe un etaj din listă îl selectează', async () => {
    renderPage('/buildings/1?floor=20');
    await screen.findByRole('img', { name: 'Planul etajului: 3 ieșiri' });

    await userEvent.click(screen.getByRole('button', { name: /Parter/ }));

    expect(await screen.findByRole('img', { name: 'Planul etajului: 4 ieșiri' })).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Etajul în care te afli' })).toHaveValue('10');
  });

  it('afișează eroarea pentru o clădire inexistentă', async () => {
    renderPage('/buildings/99');
    expect(await screen.findByRole('alert')).toHaveTextContent('nu există');
  });
});

describe('BuildingPage — ruta de evacuare', () => {
  let fetch: ReturnType<typeof mockFetch>;

  beforeEach(() => {
    fetch = mockFetch({
      '/api/buildings/1': building,
      '/api/floors/10': floorPlan(10, 4),
      '/api/floors/20': floorPlan(20, 3),
      '/api/route?floorId=10&roomId=101': routeFromHol,
      '/api/route?floorId=10&roomId=103': { ...routeFromHol, room: { id: 103, name: 'BIROU' }, length_m: 9.6 },
      '/api/route?floorId=10&x=3.00&y=4.00': { ...routeFromHol, room: null, start: [3, 4] },
    });
  });

  /** SVG-ul planului 10 × 8 m (viewBox 12 × 10) desenat la 120 × 100 px → 10 px pe metru. */
  async function planSvg() {
    const svg = await screen.findByRole('img', { name: 'Planul etajului: 4 ieșiri' });
    svg.getBoundingClientRect = () => ({ left: 0, top: 0, width: 120, height: 100 }) as DOMRect;
    return svg;
  }

  /** Punct pe plan (metri) → coordonate de click. */
  const at = (x: number, y: number) => ({ clientX: (x + 1) * 10, clientY: (8 - y + 1) * 10 });

  it('alegerea camerei din listă afișează ieșirea, distanța și ruta', async () => {
    renderPage();
    const list = await screen.findByRole('combobox', { name: 'Camera în care te afli' });

    await userEvent.selectOptions(list, '101');

    expect(await screen.findByText('Ieșirea 1 — 23 m')).toBeInTheDocument();
    expect(screen.getByRole('status', { name: 'Ruta de evacuare' })).toHaveTextContent('din HOL');
    const route = screen.getByTestId('route');
    expect(route.querySelector('.plan__route')).toHaveAttribute('points', '5,4 2,6 0,8');
    expect(screen.getByTestId('start-marker')).toBeInTheDocument();
  });

  it('afișează pașii rutei sub plan, când backend-ul îi trimite', async () => {
    fetch = mockFetch({
      '/api/buildings/1': building,
      '/api/floors/10': floorPlan(10, 4),
      '/api/route?floorId=10&roomId=101': { ...routeFromHol, steps: stepsFromHol },
    });
    renderPage();

    await userEvent.selectOptions(await screen.findByRole('combobox', { name: 'Camera în care te afli' }), '101');

    const steps = await screen.findByRole('region', { name: 'Pașii spre ieșire' });
    expect(within(steps).getAllByRole('listitem')).toHaveLength(3);
    expect(steps).toHaveTextContent('Ieși pe ușă în HOL RECEPTIE și virează la stânga');
    expect(steps).toHaveTextContent('Ieșirea 1 — ai ajuns în siguranță');
  });

  it('fără pași în răspuns (backend vechi), pagina arată doar ruta', async () => {
    renderPage();
    await userEvent.selectOptions(await screen.findByRole('combobox', { name: 'Camera în care te afli' }), '101');

    expect(await screen.findByText('Ieșirea 1 — 23 m')).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Pașii spre ieșire' })).not.toBeInTheDocument();
  });

  it('click oriunde pe plan cere ruta din acel punct', async () => {
    renderPage();
    const svg = await planSvg();

    fireEvent.click(svg, at(3, 4));

    expect(await screen.findByText('Ieșirea 1 — 23 m')).toBeInTheDocument();
    expect(fetch).toHaveBeenCalledWith(expect.stringContaining('/api/route?floorId=10&x=3.00&y=4.00'), expect.anything());
    expect(screen.getByRole('status', { name: 'Ruta de evacuare' })).toHaveTextContent('din punctul ales');
  });

  it('click lângă eticheta unei camere alege camera și o selectează în listă', async () => {
    renderPage();
    const svg = await planSvg();

    fireEvent.click(svg, at(8.5, 6.5));

    expect(await screen.findByText('Ieșirea 1 — 10 m')).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Camera în care te afli' })).toHaveValue('103');
    expect(screen.getByRole('status', { name: 'Ruta de evacuare' })).toHaveTextContent('din BIROU 2');
  });

  it('afișează mesajul backend-ului când nu există rută', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url.includes('/api/route')) {
          return new Response(JSON.stringify({ status: 422, detail: 'Toate ieșirile sunt în zone blocate.' }), {
            status: 422,
          });
        }
        const body = url.endsWith('/api/buildings/1') ? building : floorPlan(10, 4);
        return new Response(JSON.stringify(body), { status: 200 });
      }),
    );
    renderPage();

    await userEvent.selectOptions(await screen.findByRole('combobox', { name: 'Camera în care te afli' }), '101');

    expect(await screen.findByText('Toate ieșirile sunt în zone blocate.')).toBeInTheDocument();
    expect(screen.queryByTestId('route')).not.toBeInTheDocument();
  });

  it('schimbarea etajului șterge ruta veche', async () => {
    renderPage();
    await userEvent.selectOptions(await screen.findByRole('combobox', { name: 'Camera în care te afli' }), '101');
    await screen.findByTestId('route');

    await userEvent.click(screen.getByRole('button', { name: /Etaj 1/ }));

    await screen.findByRole('img', { name: 'Planul etajului: 3 ieșiri' });
    expect(screen.queryByTestId('route')).not.toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: 'Camera în care te afli' })).toHaveValue('');
  });
});

describe('BuildingPage — incendiu simulat', () => {
  /** Ce răspunde backend-ul fals; testele schimbă ruta sau starea între pași. */
  let backend: { route: EvacRoute | { status: number; detail: string }; fire: FireState };
  let posts: { url: string; body: unknown }[];

  beforeEach(() => {
    backend = { route: routeFrom103ViaHol, fire: fireState() };
    posts = [];
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
        if (init?.method === 'POST') {
          posts.push({ url, body: JSON.parse(String(init.body)) });
          if (url.endsWith('/api/fire/start')) {
            return backend.fire.status === 'RUNNING'
              ? json({ status: 409, detail: 'Pe etajul 10 arde deja un incendiu.' }, 409)
              : json((backend.fire = fireState({ 103: 'SMOKE' }, {}, [101])));
          }
          if (url.endsWith('/api/fire/stop')) return json((backend.fire = { ...backend.fire, status: 'STOPPED' }));
          if (url.endsWith('/api/fire/reset')) return json((backend.fire = fireState()));
          if (url.endsWith('/api/occupants/reports')) {
            const b = JSON.parse(String(init.body));
            return json({ id: posts.length, session_tag: String(b.sessionId).slice(0, 8), type: b.type, status: 'UNCONFIRMED' }, 201);
          }
        }
        if (url.includes('/api/occupants/blocked')) return json({ floor_id: 10, rooms: [] });
        if (url.endsWith('/api/buildings/1')) return json(building);
        if (url.endsWith('/api/floors/10')) return json(floorPlan(10, 4));
        if (url.endsWith('/api/floors/10/room-areas')) return json(areasFloor10);
        if (url.includes('/api/fire/state')) return json(backend.fire);
        if (url.includes('/api/route')) {
          const r = backend.route;
          return 'status' in r ? json(r, r.status) : json(r);
        }
        return json({ detail: 'nu există' }, 404);
      }),
    );
  });

  async function liveSocket() {
    await screen.findByRole('img', { name: 'Planul etajului: 4 ieșiri' });
    const ws = FakeWebSocket.last();
    act(() => ws.connect());
    return ws;
  }

  async function chooseRoom103() {
    await userEvent.selectOptions(await screen.findByRole('combobox', { name: 'Camera în care te afli' }), '103');
    expect(await screen.findByText('Ieșirea 1 — 10 m')).toBeInTheDocument();
  }

  it('se abonează la etaj și colorează camerele după starea primită', async () => {
    renderPage();
    const ws = await liveSocket();

    expect(ws.sent.some((f) => f.includes('destination:/topic/floor/10'))).toBe(true);
    expect(await screen.findByText('Actualizări live')).toBeInTheDocument();

    act(() => ws.push(fireState({ 101: 'FIRE', 102: 'SMOKE', 103: 'HEAT' })));
    expect(await screen.findByTestId('fire-room-101')).toHaveAttribute('data-state', 'FIRE');
    expect(screen.getByTestId('fire-room-101')).toHaveClass('plan__fire--fire');
    expect(screen.getByTestId('fire-room-102')).toHaveClass('plan__fire--smoke');
    expect(screen.getByTestId('fire-room-103')).toHaveClass('plan__fire--heat');
    // Suprafața camerei (dreptunghiul din room-areas), nu doar un punct.
    expect(screen.getByTestId('fire-room-101').tagName).toBe('path');

    act(() => ws.push(fireState({ 102: 'SMOKE' }, {}, [101])));
    expect(await screen.findByTestId('fire-room-101')).toHaveAttribute('data-state', 'PREDICTED');
    expect(screen.getByTestId('fire-room-101')).toHaveClass('plan__fire--predicted');
    expect(screen.queryByTestId('fire-room-103')).not.toBeInTheDocument();
    expect(screen.getByText(/Predicție/)).toBeInTheDocument();
  });

  it('când focul blochează drumul, recalculează ruta și afișează alerta și distanța până la foc', async () => {
    renderPage();
    const ws = await liveSocket();
    await chooseRoom103();
    expect(screen.queryByTestId('fire-distance')).not.toBeInTheDocument();

    backend.route = routeFrom103ToExit2;
    act(() => ws.push(fireState({ 101: 'FIRE' })));

    const alert = await screen.findByText('Drum schimbat — focul a blocat HOL');
    expect(alert.closest('[role="alert"]')).toHaveTextContent('Noua rută: Ieșirea 2 — 12 m');
    expect(screen.getByText('Ieșirea 2 — 12 m')).toBeInTheDocument();
    // Ruta veche se estompează; cea nouă se desenează.
    expect(screen.getByTestId('old-route')).toBeInTheDocument();
    expect(screen.getByTestId('route')).toHaveClass('plan__route-group--fresh');
    // BIROU (8, 6) → marginea holului (7, 5): √2 ≈ 1 m.
    expect(screen.getByTestId('fire-distance')).toHaveTextContent('Cel mai apropiat foc: 1 m în linie dreaptă (HOL)');

    await userEvent.click(screen.getByRole('button', { name: 'Am înțeles' }));
    expect(screen.queryByText('Drum schimbat — focul a blocat HOL')).not.toBeInTheDocument();
  });

  it('nu recalculează ruta dacă nu s-a schimbat starea camerelor', async () => {
    renderPage();
    const ws = await liveSocket();
    await chooseRoom103();
    act(() => ws.push(fireState({ 102: 'SMOKE' })));
    await screen.findByTestId('fire-room-102');
    const routeCalls = () => vi.mocked(fetch).mock.calls.filter(([u]) => String(u).includes('/api/route')).length;
    const before = routeCalls();

    act(() => ws.push(fireState({ 102: 'SMOKE' }, { step: 1 })));

    expect(routeCalls()).toBe(before);
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('anunță când focul taie toate drumurile', async () => {
    renderPage();
    const ws = await liveSocket();
    await chooseRoom103();

    backend.route = { status: 422, detail: 'Focul taie toate drumurile spre ieșiri.' };
    act(() => ws.push(fireState({ 101: 'FIRE' })));

    expect(await screen.findByText('Nu mai există drum sigur — focul a blocat HOL')).toBeInTheDocument();
    expect(screen.getAllByText('Focul taie toate drumurile spre ieșiri.').length).toBeGreaterThan(0);
    expect(screen.queryByTestId('route')).not.toBeInTheDocument();
  });

  it('ocupantul nu vede panoul Simulare (dar vede focul și alertele)', async () => {
    renderPage();
    const ws = await liveSocket();

    act(() => ws.push(fireState({ 101: 'FIRE' })));

    expect(await screen.findByTestId('fire-room-101')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Simulare' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Pornește foc în camera aleasă' })).not.toBeInTheDocument();
  });

  it('panoul Simulare (admin) pornește, oprește și resetează focul, cu tokenul adminului', async () => {
    renderPage('/buildings/1', 'ADMIN');
    await liveSocket();
    const startBtn = screen.getByRole('button', { name: 'Pornește foc în camera aleasă' });
    expect(startBtn).toBeDisabled();
    expect(screen.getByTestId('sim-status')).toHaveTextContent('Niciun incendiu');

    await chooseRoom103();
    await userEvent.click(startBtn);

    expect(posts[0]).toEqual({ url: expect.stringContaining('/api/fire/start'), body: { floorId: 10, roomId: 103 } });
    const startCall = vi.mocked(fetch).mock.calls.find(([u]) => String(u).endsWith('/api/fire/start'))!;
    expect((startCall[1]!.headers as Record<string, string>).Authorization).toBe('Bearer tok-admin');
    expect(await screen.findByText('Incendiu în desfășurare · pasul 0 · la fiecare 5 s')).toBeInTheDocument();
    expect(screen.getByTestId('fire-room-103')).toHaveClass('plan__fire--smoke');
    expect(startBtn).toBeDisabled();

    await userEvent.click(screen.getByRole('button', { name: 'Oprește' }));
    expect(posts[1]).toEqual({ url: expect.stringContaining('/api/fire/stop'), body: { floorId: 10 } });
    expect(await screen.findByText(/Oprit la pasul 0/)).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Resetează' }));
    expect(posts[2]).toEqual({ url: expect.stringContaining('/api/fire/reset'), body: { floorId: 10 } });
    expect(await screen.findByText('Niciun incendiu pe acest etaj.')).toBeInTheDocument();
    expect(screen.queryByTestId('fire-layer')).not.toBeInTheDocument();
  });

  it('arată eroarea backend-ului la pornire (409)', async () => {
    backend.fire = fireState({ 101: 'SMOKE' });
    backend.fire = { ...backend.fire, status: 'STOPPED' };
    renderPage('/buildings/1', 'ADMIN');
    await liveSocket();
    await chooseRoom103();
    backend.fire = { ...backend.fire, status: 'RUNNING' };

    await userEvent.click(screen.getByRole('button', { name: 'Pornește foc în camera aleasă' }));

    expect(await screen.findByText('Pe etajul 10 arde deja un incendiu.')).toBeInTheDocument();
  });

  it('afișează evenimentele detectoarelor primite pe WebSocket', async () => {
    renderPage('/buildings/1', 'ADMIN');
    const ws = await liveSocket();

    act(() =>
      ws.push(
        fireState(
          { 101: 'SMOKE' },
          {
            new_events: [
              { id: 5, step: 0, at: '2026-11-08T16:00:00Z', type: 'SMOKE', room_id: 101, room_name: 'HOL', detector_id: 9 },
            ],
          },
        ),
      ),
    );

    const log = await screen.findByRole('list', { name: 'Evenimente de la detectoare' });
    expect(log).toHaveTextContent('fum în HOL');
  });
});

describe('BuildingPage — ocupantul în timpul incendiului', () => {
  let posts: { url: string; body: Record<string, unknown> }[];
  let currentRoute: EvacRoute;

  beforeEach(() => {
    posts = [];
    currentRoute = routeFrom103ViaHol;
    sessionStorage.clear();
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
        if (init?.method === 'POST') {
          const body = JSON.parse(String(init.body));
          posts.push({ url, body });
          return json({ id: posts.length, session_tag: String(body.sessionId).slice(0, 8), type: body.type }, 201);
        }
        if (url.endsWith('/api/buildings/1')) return json(building);
        if (url.endsWith('/api/floors/10')) return json(floorPlan(10, 4));
        if (url.endsWith('/api/floors/10/room-areas')) return json(areasFloor10);
        if (url.includes('/api/fire/state')) return json(fireState({ 102: 'SMOKE' }));
        if (url.includes('/api/occupants/blocked')) return json({ floor_id: 10, rooms: [] });
        if (url.includes('/api/route')) return json(currentRoute);
        return json({ detail: 'nu există' }, 404);
      }),
    );
  });

  const bar = () => screen.getByRole('region', { name: 'Acțiuni în caz de incendiu' });

  async function ready() {
    await screen.findByRole('img', { name: 'Planul etajului: 4 ieșiri' });
    await screen.findByRole('region', { name: 'Acțiuni în caz de incendiu' });
    const ws = FakeWebSocket.last();
    act(() => ws.connect());
    return ws;
  }

  it('în timpul incendiului ocupantul vede butoanele mari; „Sunt în siguranță” merge și fără loc', async () => {
    renderPage();
    await ready();

    expect(within(bar()).getByRole('button', { name: 'Am nevoie de ajutor' })).toBeDisabled();
    expect(within(bar()).getByRole('button', { name: 'Raportează' })).toBeDisabled();
    await userEvent.click(within(bar()).getByRole('button', { name: 'Sunt în siguranță' }));

    expect(posts[0].url).toContain('/api/occupants/reports');
    expect(posts[0].body).toMatchObject({ floorId: 10, type: 'SAFE' });
    expect(String(posts[0].body.sessionId)).toMatch(/^[0-9a-f-]{36}$/);
    expect(await within(bar()).findByRole('status')).toHaveTextContent('Ai anunțat că ești în siguranță');
  });

  it('„Am nevoie de ajutor” trimite camera și motivele alese, cu același id anonim', async () => {
    renderPage();
    await ready();
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Camera în care te afli' }), '103');

    await userEvent.click(within(bar()).getByRole('button', { name: 'Am nevoie de ajutor' }));
    await userEvent.click(within(bar()).getByRole('button', { name: 'Sunt rănit' }));
    await userEvent.click(within(bar()).getByRole('button', { name: 'Mobilitate redusă' }));
    await userEvent.click(within(bar()).getByRole('button', { name: 'Trimite cererea de ajutor' }));

    expect(posts[0].body).toMatchObject({ floorId: 10, roomId: 103, type: 'NEED_HELP', reasons: ['INJURED', 'REDUCED_MOBILITY'] });
    expect(await within(bar()).findByRole('status')).toHaveTextContent('Cererea de ajutor a fost trimisă dispeceratului (BIROU 2)');

    await userEvent.click(within(bar()).getByRole('button', { name: 'Sunt în siguranță' }));
    expect(posts[1].body.sessionId).toBe(posts[0].body.sessionId);
  });

  it('„Raportează” → „Drum blocat” trimite locul ales pe plan', async () => {
    renderPage();
    await ready();
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Camera în care te afli' }), '101');

    await userEvent.click(within(bar()).getByRole('button', { name: 'Raportează' }));
    await userEvent.click(within(bar()).getByRole('button', { name: 'Drum blocat' }));

    expect(posts[0].body).toMatchObject({ floorId: 10, roomId: 101, type: 'ROUTE_BLOCKED' });
    expect(posts[0].body).not.toHaveProperty('reasons');
    expect(await within(bar()).findByRole('status')).toHaveTextContent(/Ai raportat drum blocat \(HOL\) · .+ · neconfirmat/);
  });

  it('un „drum blocat” raportat de alt ocupant îi schimbă ruta și apare pe plan', async () => {
    renderPage();
    const ws = await ready();
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Camera în care te afli' }), '103');
    expect(await screen.findByText('Ieșirea 1 — 10 m')).toBeInTheDocument();

    currentRoute = routeFrom103ToExit2;
    act(() =>
      ws.pushTo('/topic/floor/10/reports', {
        floor_id: 10,
        rooms: [{ room_id: 101, room_name: 'HOL', reports: 1, cost_factor: 5, last_at: '2026-11-08T10:00:00Z' }],
      }),
    );

    expect(await screen.findByText('Drum schimbat — alți ocupanți au raportat drum blocat în HOL')).toBeInTheDocument();
    expect(screen.getByText('Ieșirea 2 — 12 m')).toBeInTheDocument();
    expect(screen.getByTestId('blocked-room-101')).toBeInTheDocument();
    expect(screen.getByText(/Drum blocat \(raportat, neconfirmat\)/)).toBeInTheDocument();
  });

  it('fără incendiu nu apar butoanele; adminul nu le are nici în timpul incendiului', async () => {
    vi.mocked(fetch).mockImplementation(async (input: RequestInfo | URL) => {
      const url = String(input);
      const body = url.endsWith('/api/buildings/1')
        ? building
        : url.endsWith('/api/floors/10')
          ? floorPlan(10, 4)
          : url.includes('/api/fire/state')
            ? fireState()
            : null;
      return body ? new Response(JSON.stringify(body), { status: 200 }) : new Response('{}', { status: 404 });
    });
    const first = renderPage();
    await screen.findByRole('img', { name: 'Planul etajului: 4 ieșiri' });
    expect(screen.queryByRole('region', { name: 'Acțiuni în caz de incendiu' })).not.toBeInTheDocument();
    first.unmount();

    vi.mocked(fetch).mockImplementation(async (input: RequestInfo | URL) => {
      const url = String(input);
      const body = url.endsWith('/api/buildings/1')
        ? building
        : url.endsWith('/api/floors/10')
          ? floorPlan(10, 4)
          : url.includes('/api/fire/state')
            ? fireState({ 101: 'FIRE' })
            : null;
      return body ? new Response(JSON.stringify(body), { status: 200 }) : new Response('{}', { status: 404 });
    });
    renderPage('/buildings/1', 'ADMIN');
    await screen.findByRole('heading', { name: 'Simulare' });
    expect(screen.queryByRole('region', { name: 'Acțiuni în caz de incendiu' })).not.toBeInTheDocument();
  });
});

describe('changedRouteAlert', () => {
  const areas = indexAreas(areasFloor10);

  it('după resetare spune că drumul s-a actualizat, nu că focul l-a blocat', () => {
    expect(changedRouteAlert(routeFrom103ToExit2, routeFrom103ViaHol, fireState(), areas)).toMatchObject({
      kind: 'info',
      title: 'Drum actualizat — simularea a fost oprită și resetată',
    });
  });

  it('fără cameră blocată pe drum și cu aceeași ieșire nu e alertă (doar ajustare)', () => {
    const adjusted = { ...routeFrom103ToExit2, exit: routeFrom103ViaHol.exit };
    expect(changedRouteAlert(routeFrom103ViaHol, adjusted, fireState({ 103: 'SMOKE' }), areas)).toBeNull();
  });

  it('focul din camera ta schimbă ieșirea', () => {
    expect(changedRouteAlert(routeFrom103ViaHol, routeFrom103ToExit2, fireState({ 103: 'SMOKE' }), areas)?.title).toBe(
      'Drum schimbat — focul e chiar în camera ta (BIROU)',
    );
  });

  it('fumul pe drumul vechi', () => {
    expect(changedRouteAlert(routeFrom103ViaHol, routeFrom103ToExit2, fireState({ 101: 'SMOKE' }), areas)?.title).toBe(
      'Drum schimbat — fum pe drumul vechi (HOL)',
    );
  });
});

describe('roomOptions', () => {
  it('ordonează camerele și numerotează numele repetate', () => {
    expect(roomOptions(floorPlan(10, 1).rooms)).toEqual([
      { id: 102, label: 'BIROU 1' },
      { id: 103, label: 'BIROU 2' },
      { id: 101, label: 'HOL' },
    ]);
  });
});
