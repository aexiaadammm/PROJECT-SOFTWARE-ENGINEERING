/** Client pentru backend-ul FireEvac (Spring Boot). JSON-ul folosește chei snake_case. */

export const API_URL = (import.meta.env.VITE_API_URL ?? 'http://localhost:8080').replace(/\/+$/, '');

export type Point = [number, number];

export interface FloorSummary {
  id: number;
  level: number;
  name: string;
  title: string | null;
  width_m: number | null;
  height_m: number | null;
}

export interface Building {
  id: number;
  name: string;
  latitude: number;
  longitude: number;
  floors: FloorSummary[];
}

export interface Marker {
  id?: number;
  pos: Point;
  block: string | null;
}

export interface Room {
  id: number;
  name: string;
  type: string | null;
  pos: Point;
}

/** Ruta de evacuare (GET /api/route). Coordonate în metri, ca planul. */
export interface EvacRoute {
  floor_id: number;
  start: Point;
  room: { id: number; name: string } | null;
  exit: { id: number; number: number; label: string; block: string | null; pos: Point };
  length_m: number;
  points: Point[];
}

/** De unde pornește ruta: o cameră din plan sau un punct oarecare. */
export type RouteStart = { roomId: number } | { x: number; y: number };

/** Etajul complet (formatul floor.json). Coordonate în metri, (0,0) în colțul stânga-jos. */
export interface FloorPlan {
  id: number;
  building_id: number;
  name: string;
  level: number;
  title: string | null;
  size_m: Point | null;
  walls: [number, number, number, number][];
  doors: { hinge: Point; closed_end: Point; open_end: Point; width_m: number | null }[];
  stairs: { bbox: [number, number, number, number] }[];
  rooms: Room[];
  exits: Marker[];
  entrances: Marker[];
  evacuation_arrows: (Marker & { dir: Point | null })[];
  hydrants: Marker[];
  extinguishers: Marker[];
  detectors: Marker[];
}

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

async function getJson<T>(path: string, signal?: AbortSignal): Promise<T> {
  let res: Response;
  try {
    res = await fetch(`${API_URL}${path}`, { headers: { Accept: 'application/json' }, signal });
  } catch (e) {
    if ((e as Error).name === 'AbortError') throw e;
    throw new ApiError(0, `Serverul nu răspunde (${API_URL}). Backend-ul este pornit?`);
  }
  if (!res.ok) {
    // Spring trimite erorile ca application/problem+json, cu mesajul în „detail”.
    let detail = `Eroare ${res.status}`;
    try {
      const body = await res.json();
      if (body && typeof body.detail === 'string') detail = body.detail;
    } catch {
      /* corp gol sau non-JSON */
    }
    throw new ApiError(res.status, detail);
  }
  return res.json() as Promise<T>;
}

export const fetchBuildings = (signal?: AbortSignal) => getJson<Building[]>('/api/buildings', signal);
export const fetchBuilding = (id: number | string, signal?: AbortSignal) =>
  getJson<Building>(`/api/buildings/${encodeURIComponent(id)}`, signal);
export const fetchFloor = (id: number | string, signal?: AbortSignal) =>
  getJson<FloorPlan>(`/api/floors/${encodeURIComponent(id)}`, signal);

export function fetchRoute(floorId: number, start: RouteStart, signal?: AbortSignal) {
  const q = new URLSearchParams({ floorId: String(floorId) });
  if ('roomId' in start) {
    q.set('roomId', String(start.roomId));
  } else {
    q.set('x', start.x.toFixed(2));
    q.set('y', start.y.toFixed(2));
  }
  return getJson<EvacRoute>(`/api/route?${q}`, signal);
}

export function errorMessage(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}
