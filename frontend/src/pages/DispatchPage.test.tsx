import { act, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { fireEvent } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import DispatchPage, { ago } from './DispatchPage';
import { AuthProvider } from '../auth';
import type { OccupantsUpdate, OccupantView } from '../api';
import { FakeWebSocket } from '../test/fakeWebSocket';
import { areasFloor10, building, fireState, floorPlan } from '../test/fixtures';

/** Date de test (nu sunt reale). Etajul 10: HOL (101) arde, BIROU 102 are fum; vecini: 101–102, 101–103. */
const plan = { ...floorPlan(10, 2), entrances: [{ id: 50, pos: [10, 4] as [number, number], block: 'Intrare pompieri' }] };
plan.exits = plan.exits.map((e, i) => ({ ...e, id: 60 + i }));
const areas = {
  ...areasFloor10,
  rooms: areasFloor10.rooms.map((r) => ({ ...r, neighbours: r.id === 101 ? [102, 103] : [101] })),
};
const person = (tag: string, status: OccupantView['status'], room: number, pos: [number, number], reasons: OccupantView['reasons'] = []): OccupantView => ({
  session_tag: tag,
  status,
  floor_id: 10,
  room_id: room,
  room_name: room === 101 ? 'HOL' : 'BIROU',
  pos,
  reasons,
  since: '2026-11-08T10:00:00Z',
  last_at: '2026-11-08T10:00:00Z',
});
const occupants: OccupantsUpdate = {
  building_id: 1,
  at: '2026-11-08T10:00:00Z',
  report: null,
  emergencies: [],
  safe_count: 1,
  hazards: [],
  occupants: [
    person('aaaa1111', 'NEED_HELP', 103, [8, 6], ['REDUCED_MOBILITY']),
    person('bbbb2222', 'NEED_HELP', 102, [2, 6], ['TRAPPED']),
    person('cccc3333', 'SAFE', 103, [9, 7]),
    person('dddd4444', 'UNKNOWN', 101, [5, 3]),
  ],
};
const events = [
  { id: 1, incident_id: 7, step: 0, at: '2026-11-08T10:00:00Z', type: 'SMOKE', room_id: 101, room_name: 'HOL', detector_id: 1 },
  { id: 2, incident_id: 7, step: 1, at: '2026-11-08T10:00:05Z', type: 'HEAT', room_id: 101, room_name: 'HOL', detector_id: 1 },
  { id: 3, incident_id: 7, step: 2, at: '2026-11-08T10:00:10Z', type: 'FIRE', room_id: 101, room_name: 'HOL', detector_id: 1 },
  { id: 4, incident_id: 7, step: 3, at: '2026-11-08T10:00:15Z', type: 'SMOKE', room_id: 102, room_name: 'BIROU', detector_id: 2 },
];
const rescue = {
  floor_id: 10,
  entry: { kind: 'ENTRANCE', id: 50, label: 'Intrarea 1', block: 'Intrare pompieri', pos: [10, 4] },
  target: [8, 6],
  length_m: 13.6,
  points: [
    [10, 4],
    [9, 5],
    [8, 6],
  ],
};

let calls: string[];

beforeEach(() => {
  calls = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      calls.push(url);
      const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });
      if (url.endsWith('/api/dispatch/overview')) return json({ at: '2026-11-08T10:00:00Z', fires: [] });
      if (url.endsWith('/api/buildings')) return json([building]);
      if (url.endsWith('/api/dispatch/buildings/1/occupants')) return json(occupants);
      if (url.endsWith('/api/floors/10')) return json(plan);
      if (url.endsWith('/api/floors/10/room-areas')) return json(areas);
      if (url.includes('/api/fire/state')) return json(fireState({ 101: 'FIRE', 102: 'SMOKE' }, { incident_id: 7 }, [103]));
      if (url.includes('/api/fire/incidents')) {
        return json([{ id: 7, floor_id: 10, origin_room_id: 101, origin_room: 'HOL', step_seconds: 5, status: 'RUNNING', started_at: '2026-11-08T10:00:00Z', ended_at: null }]);
      }
      if (url.endsWith('/api/fire/7/events')) return json(events);
      if (url.includes('/api/dispatch/route')) return json(rescue);
      if (url.endsWith('/api/auth/me')) return json({ role: 'FIREFIGHTER', label: 'Pompier', token: null, expires_at: null });
      return new Response('{}', { status: 404 });
    }),
  );
});

function renderPage() {
  return render(
    <AuthProvider initial={{ role: 'FIREFIGHTER', token: 'tok-ff' }}>
      <MemoryRouter future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>
        <DispatchPage />
      </MemoryRouter>
    </AuthProvider>,
  );
}

const helpList = () => screen.getByRole('heading', { name: 'Persoane care au nevoie de ajutor' }).closest('section')!;

describe('DispatchPage', () => {
  it('lista de ajutor e sortată după urgență și arată sursa fiecărei informații', async () => {
    renderPage();
    await screen.findByTestId('fire-room-101');

    const items = within(helpList()).getAllByRole('button');
    expect(items).toHaveLength(2);
    // BIROU 102: fum în cameră + „blocat” → primul.
    expect(items[0]).toHaveTextContent('BIROU');
    expect(items[0]).toHaveTextContent('blocat');
    expect(items[0]).toHaveTextContent('camera: fum');
    expect(within(items[0]).getAllByText('detector (simulat)').length).toBeGreaterThan(0);
    expect(within(items[0]).getByText('raport ocupant (neconfirmat)')).toBeInTheDocument();
    expect(items[1]).toHaveTextContent('mobilitate redusă');
    expect(items[1]).toHaveTextContent(/la \d+ m de foc/);
  });

  it('planul arată focul live, zonele prezise, săgețile de extindere și ocupanții colorați', async () => {
    renderPage();

    expect(await screen.findByTestId('fire-room-101')).toHaveAttribute('data-state', 'FIRE');
    expect(screen.getByTestId('fire-room-103')).toHaveAttribute('data-state', 'PREDICTED');
    // O singură săgeată: din HOL (atins) spre BIROU 103 (vecin neatins).
    expect(screen.getByTestId('spread-arrows').querySelectorAll('line')).toHaveLength(1);
    expect(screen.getByTestId('person-bbbb2222')).toHaveClass('plan__person--need_help');
    expect(screen.getByTestId('person-cccc3333')).toHaveClass('plan__person--safe');
    expect(screen.getByTestId('person-dddd4444')).toHaveClass('plan__person--unknown');
    expect(screen.getByText(/Urmează probabil: BIROU/)).toBeInTheDocument();
  });

  it('click pe o persoană cere ruta de intervenție de la intrarea aleasă și o desenează', async () => {
    renderPage();
    await screen.findByTestId('fire-room-101');

    await userEvent.click(screen.getByTestId('person-aaaa1111'));

    expect(await screen.findByTestId('rescue-route')).toBeInTheDocument();
    expect(calls.find((u) => u.includes('/api/dispatch/route'))).toContain(
      '/api/dispatch/route?floorId=10&entryKind=ENTRANCE&entryId=50&x=8.00&y=6.00',
    );
    const status = screen.getByRole('status', { name: 'Ruta de intervenție' });
    expect(status).toHaveTextContent('Intrarea 1 → BIROU — 14 m');
    expect(screen.getByTestId('rescue-route').querySelector('.plan__rescue')).toBeInTheDocument();
    // Ruta de evacuare (verde) nu e desenată pe dispecerat.
    expect(screen.queryByTestId('route')).not.toBeInTheDocument();
  });

  it('alegerea altei intrări recalculează ruta', async () => {
    renderPage();
    await screen.findByTestId('fire-room-101');
    await userEvent.click(within(helpList()).getAllByRole('button')[1]);
    await screen.findByTestId('rescue-route');

    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Intrarea echipei' }), 'EXIT:61');

    await vi.waitFor(() => expect(calls.some((u) => u.includes('entryKind=EXIT&entryId=61'))).toBe(true));
  });

  it('replay: sliderul arată starea de la pasul ales', async () => {
    renderPage();
    await screen.findByTestId('fire-room-101');

    await userEvent.selectOptions(await screen.findByRole('combobox', { name: 'Incendiul' }), '7');
    const slider = await screen.findByRole('slider', { name: 'Momentul din replay' });
    expect(slider).toHaveValue('3');
    expect(screen.getByRole('status')).toHaveTextContent('Replay: incendiul #7');

    fireEvent.change(slider, { target: { value: '0' } });
    expect(screen.getByTestId('fire-room-101')).toHaveAttribute('data-state', 'SMOKE');
    expect(screen.queryByTestId('fire-room-102')?.getAttribute('data-state')).toBe('PREDICTED');
    expect(screen.queryByTestId('person-bbbb2222')).not.toBeInTheDocument();

    fireEvent.change(slider, { target: { value: '3' } });
    expect(screen.getByTestId('fire-room-102')).toHaveAttribute('data-state', 'SMOKE');

    await userEvent.click(screen.getByRole('button', { name: 'Înapoi la live' }));
    expect(screen.queryByRole('slider')).not.toBeInTheDocument();
    expect(screen.getByTestId('person-bbbb2222')).toBeInTheDocument();
  });

  it('ocupanții se actualizează live pe WebSocket (cu tokenul pompierului)', async () => {
    renderPage();
    await screen.findByTestId('fire-room-101');
    await vi.waitFor(() => expect(FakeWebSocket.instances.length).toBeGreaterThanOrEqual(2));
    const staff = FakeWebSocket.instances.find((w) => {
      w.connect();
      return w.sent[0].includes('Authorization:Bearer tok-ff');
    })!;
    expect(staff.sent.some((f) => f.includes('destination:/topic/building/1/occupants'))).toBe(true);

    act(() =>
      staff.pushTo('/topic/building/1/occupants', {
        ...occupants,
        occupants: occupants.occupants!.map((o) => (o.session_tag === 'bbbb2222' ? { ...o, status: 'SAFE', reasons: [] } : o)),
      }),
    );

    expect(within(helpList()).getAllByRole('button')).toHaveLength(1);
    expect(screen.getByTestId('person-bbbb2222')).toHaveClass('plan__person--safe');
  });
});

describe('ago', () => {
  it('spune de cât timp', () => {
    const t0 = Date.parse('2026-11-08T10:00:00Z');
    expect(ago('2026-11-08T10:00:00Z', t0 + 45_000)).toBe('de 45 s');
    expect(ago('2026-11-08T10:00:00Z', t0 + 3 * 60_000)).toBe('de 3 min');
    expect(ago('2026-11-08T10:00:00Z', t0 + 65 * 60_000)).toBe('de 1 h 5 min');
  });
});
