import { fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import BuildingPage, { roomOptions } from './BuildingPage';
import { building, floorPlan, mockFetch, routeFromHol } from '../test/fixtures';

function ShowLocation() {
  const loc = useLocation();
  return <output data-testid="location">{loc.pathname + loc.search}</output>;
}

function renderPage(url = '/buildings/1') {
  return render(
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
    </MemoryRouter>,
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

describe('roomOptions', () => {
  it('ordonează camerele și numerotează numele repetate', () => {
    expect(roomOptions(floorPlan(10, 1).rooms)).toEqual([
      { id: 102, label: 'BIROU 1' },
      { id: 103, label: 'BIROU 2' },
      { id: 101, label: 'HOL' },
    ]);
  });
});
