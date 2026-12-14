import type {
  Building,
  EvacRoute,
  FireState,
  FloorPlan,
  Point,
  RoomAreas,
  RoomFireState,
  RouteStep,
} from '../api';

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
    rooms: [
      { id: 101, name: 'HOL', type: 'HOL', pos: [5, 4] },
      { id: 102, name: 'BIROU', type: 'BIROU', pos: [2, 6] },
      { id: 103, name: 'BIROU', type: 'BIROU', pos: [8, 6] },
    ],
    exits: Array.from({ length: exits }, (_, i) => ({ pos: [i, 0] as [number, number], block: 'Exit' })),
    entrances: [],
    evacuation_arrows: [],
    hydrants: [],
    extinguishers: [],
    detectors: [],
  };
}

/** Rută de test de pe etajul 10, din camera HOL până la ieșirea 1. */
export const routeFromHol: EvacRoute = {
  floor_id: 10,
  start: [5, 4],
  room: { id: 101, name: 'HOL' },
  exit: { id: 7, number: 1, label: 'Ieșirea 1', block: 'Exit', pos: [0, 0] },
  length_m: 23.4,
  points: [
    [5, 4],
    [2, 2],
    [0, 0],
  ],
};

/** Pașii rutei din HOL (forma răspunsului GET /api/route); pericolele sunt SIMULATE. */
export const stepsFromHol: RouteStep[] = [
  {
    type: 'start',
    distance_m: 4.2,
    text: 'Pornește din HOL',
    landmark: 'HOL',
    point: [5, 4],
    hazard: {
      room_id: 102,
      room: 'BIROU',
      state: 'SMOKE',
      distance_m: 3.1,
      direction: 'right',
      text: 'Fum la 3 m în dreapta (BIROU)',
    },
  },
  {
    type: 'turn-left',
    distance_m: 2.8,
    text: 'Ieși pe ușă în HOL RECEPTIE și virează la stânga',
    landmark: 'HOL RECEPTIE',
    point: [2, 2],
    hazard: null,
  },
  {
    type: 'arrive',
    distance_m: 0,
    text: 'Ieșirea 1 — ai ajuns în siguranță',
    landmark: 'Ieșirea 1',
    point: [0, 0],
    hazard: {
      room_id: 103,
      room: 'BIROU',
      state: 'FIRE',
      distance_m: 9.2,
      direction: 'behind',
      text: 'Foc la 9 m în spate (BIROU)',
    },
  },
];

/**
 * Suprafețele camerelor de pe etajul 10 (plan 10 × 8 m): HOL în mijloc-jos, câte un BIROU în stânga-sus și
 * dreapta-sus.
 */
export const areasFloor10: RoomAreas = {
  floor_id: 10,
  cell_m: 0.25,
  rooms: [
    { id: 101, rects: [[3, 1, 4, 4]] },
    { id: 102, rects: [[0, 5, 3, 3]] },
    { id: 103, rects: [[7, 5, 3, 3]] },
  ],
};

/** Starea focului SIMULAT pe etajul 10; camerele nemenționate sunt CLEAR. */
export function fireState(
  states: Partial<Record<101 | 102 | 103, RoomFireState>> = {},
  extra: Partial<FireState> = {},
  predictedIds: number[] = [],
): FireState {
  const names: Record<number, string> = { 101: 'HOL', 102: 'BIROU', 103: 'BIROU' };
  const pos: Record<number, Point> = { 101: [5, 4], 102: [2, 6], 103: [8, 6] };
  return {
    floor_id: 10,
    incident_id: Object.keys(states).length > 0 ? 1 : null,
    status: Object.keys(states).length > 0 ? 'RUNNING' : 'NONE',
    step: 0,
    step_seconds: 5,
    updated_at: '2026-11-08T16:00:00Z',
    rooms: [101, 102, 103].map((id) => ({
      id,
      name: names[id],
      pos: pos[id],
      state: states[id as 101] ?? 'CLEAR',
      predicted: predictedIds.includes(id),
    })),
    detectors: [],
    new_events: [],
    ...extra,
  };
}

/** Din BIROU (103) prin HOL până la ieșirea 1, și varianta pe la ieșirea 2 (ocolind HOL). */
export const routeFrom103ViaHol: EvacRoute = {
  floor_id: 10,
  start: [8, 6],
  room: { id: 103, name: 'BIROU' },
  exit: { id: 7, number: 1, label: 'Ieșirea 1', block: 'Exit', pos: [0, 0] },
  length_m: 10.2,
  points: [
    [8, 6],
    [5, 3],
    [0, 0],
  ],
};
export const routeFrom103ToExit2: EvacRoute = {
  ...routeFrom103ViaHol,
  exit: { id: 8, number: 2, label: 'Ieșirea 2', block: 'Exit', pos: [1, 0] },
  length_m: 12.4,
  points: [
    [8, 6],
    [9.5, 0.5],
    [1, 0],
  ],
};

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
