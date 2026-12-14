import { forwardRef, useImperativeHandle, type ReactNode } from 'react';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import MapPage from './MapPage';
import { building, mockFetch } from '../test/fixtures';

// jsdom nu poate desena o hartă Leaflet: înlocuim componentele cu elemente simple.
const mapApi = vi.hoisted(() => ({ flyTo: vi.fn(), setView: vi.fn(), fitBounds: vi.fn(), invalidateSize: vi.fn() }));
vi.mock('react-leaflet', () => ({
  MapContainer: forwardRef(function MapContainer({ children }: { children: ReactNode }, ref) {
    useImperativeHandle(ref, () => mapApi);
    return <div data-testid="map">{children}</div>;
  }),
  TileLayer: () => null,
  Marker: ({ title, eventHandlers }: { title: string; eventHandlers: { click: () => void } }) => (
    <button type="button" data-testid="marker" onClick={eventHandlers.click}>
      {title}
    </button>
  ),
  CircleMarker: () => <div data-testid="my-location" />,
}));

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/']} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>
      <Routes>
        <Route path="/" element={<MapPage />} />
        <Route path="/buildings/:id" element={<p>pagina clădirii</p>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('MapPage', () => {
  beforeEach(() => {
    mapApi.flyTo.mockReset();
    mapApi.setView.mockReset();
  });

  it('pune câte un marker pentru fiecare clădire și centrează harta pe ea', async () => {
    const second = { ...building, id: 2, name: 'Clădire demo B', latitude: 44.44, longitude: 26.05 };
    mockFetch({ '/api/buildings': [building, second] });

    renderPage();

    const markers = await screen.findAllByTestId('marker');
    expect(markers.map((m) => m.textContent)).toEqual(['Clădire demo A', 'Clădire demo B']);
    expect(mapApi.fitBounds).toHaveBeenCalled();
    // lista de sub hartă arată și numărul de etaje
    const list = screen.getByRole('complementary', { name: 'Clădiri' });
    expect(within(list).getByRole('link', { name: /Clădire demo A\s*2 etaje/ })).toBeInTheDocument();
  });

  it('click pe marker deschide pagina clădirii', async () => {
    mockFetch({ '/api/buildings': [building] });
    renderPage();

    await userEvent.click(await screen.findByTestId('marker'));

    expect(screen.getByText('pagina clădirii')).toBeInTheDocument();
  });

  it('„Folosește locația mea” centrează harta pe utilizator', async () => {
    mockFetch({ '/api/buildings': [building] });
    vi.stubGlobal('isSecureContext', true);
    vi.stubGlobal('navigator', {
      ...navigator,
      geolocation: {
        getCurrentPosition: (ok: PositionCallback) =>
          ok({ coords: { latitude: 44.45, longitude: 26.09 } } as GeolocationPosition),
      },
    });
    renderPage();

    await userEvent.click(screen.getByRole('button', { name: 'Folosește locația mea' }));

    expect(mapApi.flyTo).toHaveBeenCalledWith([44.45, 26.09], 16);
    expect(screen.getByTestId('my-location')).toBeInTheDocument();
  });

  it('arată un mesaj dacă backend-ul nu răspunde', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));
    renderPage();

    expect(await screen.findByRole('alert')).toHaveTextContent(/Backend-ul este pornit\?/);
  });
});
