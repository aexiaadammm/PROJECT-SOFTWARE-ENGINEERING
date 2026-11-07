import type { Building, FloorPlan } from '../api';

/** Date de test (nu sunt reale). */
export const building: Building = {
  id: 1,
  name: 'Clădire demo A',
  latitude: 44.4355,
  longitude: 26.0482,
  floors: [
    { id: 20, level: 1, name: 'etaj1', title: 'ETAJ 1', width_m: 49.5, height_m: 23.66 },
    { id: 10, level: 0, name: 'parter', title: 'PLAN PARTER', width_m: 40.01, height_m: 29.36 },
  ],
};

export function floorPlan(id: number, exits: number): FloorPlan {
  return {
    id,
    building_id: 1,
    name: id === 10 ? 'parter' : 'etaj1',
    level: id === 10 ? 0 : 1,
    title: null,
    size_m: [10, 8],
    walls: [
      [0, 0, 10, 0],
      [10, 0, 10, 8],
    ],
    doors: [],
    stairs: [],
    rooms: [{ name: 'HOL', type: 'HOL', pos: [5, 4] }],
    exits: Array.from({ length: exits }, (_, i) => ({ pos: [i, 0] as [number, number], block: 'Exit' })),
    entrances: [],
    evacuation_arrows: [],
    hydrants: [],
    extinguishers: [],
    detectors: [],
  };
}

/** fetch fals: răspunde după URL. */
export function mockFetch(routes: Record<string, unknown>) {
  const fn = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input);
    const path = Object.keys(routes).find((p) => url.endsWith(p));
    if (!path) {
      return new Response(JSON.stringify({ detail: 'nu există' }), { status: 404 });
    }
    return new Response(JSON.stringify(routes[path]), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    });
  });
  vi.stubGlobal('fetch', fn);
  return fn;
}
