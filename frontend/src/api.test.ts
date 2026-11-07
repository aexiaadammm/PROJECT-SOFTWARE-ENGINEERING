import { API_URL, ApiError, fetchBuildings, fetchFloor } from './api';
import { building, mockFetch } from './test/fixtures';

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

  it('spune clar când backend-ul nu e pornit', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')));

    await expect(fetchBuildings()).rejects.toThrow(/Backend-ul este pornit\?/);
  });
});
