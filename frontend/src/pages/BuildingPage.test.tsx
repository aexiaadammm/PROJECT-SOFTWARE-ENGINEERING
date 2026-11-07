import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import BuildingPage from './BuildingPage';
import { building, floorPlan, mockFetch } from '../test/fixtures';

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
    expect(screen.getByRole('combobox')).toHaveValue('10');
  });

  it('afișează eroarea pentru o clădire inexistentă', async () => {
    renderPage('/buildings/99');
    expect(await screen.findByRole('alert')).toHaveTextContent('nu există');
  });
});
