import { API_URL, ApiError, fetchBuildings, fetchFloor, fetchRoute } from './api';
import { building, mockFetch, routeFromHol } from './test/fixtures';

describe('api', () => {
  it('cere lista de clădiri de la backend', async () => {
    const fetch = mockFetch({ '/api/buildings': [building] });

    const result = await fetchBuildings();

    expect(fetch).toHaveBeenCalledWith(`${API_URL}/api/buildings`, expect.anything());
    expect(result[0].name).toBe('Clădire demo A');
  });

  it('transformă eroarea Spring (problem+json) într-un mesaj', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => new Response(JSON.stringify({ status: 404, detail: 'Etajul 99 nu există' }), { status: 404 })),
    );

    await expect(fetchFloor(99)).rejects.toEqual(new ApiError(404, 'Etajul 99 nu există'));
  });

  it('cere ruta dintr-o cameră sau dintr-un punct', async () => {
    const fetch = mockFetch({
      '/api/route?floorId=10&roomId=101': routeFromHol,
      '/api/route?floorId=10&x=3.25&y=4.00': { ...routeFromHol, room: null },
    });

    expect((await fetchRoute(10, { roomId: 101 })).exit.label).toBe('Ieșirea 1');
    expect((await fetchRoute(10, { x: 3.251, y: 4 })).room).toBeNull();
    expect(fetch).toHaveBeenCalledWith(`${API_URL}/api/route?floorId=10&x=3.25&y=4.00`, expect.anything());
  });

  it('spune clar când backend-ul nu e pornit', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));

    await expect(fetchBuildings()).rejects.toThrow(/Backend-ul este pornit\?/);
  });
});
