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
  /** Instrucțiunile pas cu pas (lipsesc la backend-uri mai vechi). */
  steps?: RouteStep[];
}

export type RouteStepType =
  | 'start'
  | 'straight'
  | 'slight-left'
  | 'turn-left'
  | 'slight-right'
  | 'turn-right'
  | 'u-turn'
  | 'arrive';

/** Cel mai apropiat pericol (SIMULAT) față de un pas, cu direcția față de sensul de mers. */
export interface RouteHazard {
  room_id: number;
  room: string;
  state: 'SMOKE' | 'HEAT' | 'FIRE';
  distance_m: number;
  direction: 'ahead' | 'left' | 'right' | 'behind' | 'here';
  text: string;
}

/** Un pas de navigare: ce faci aici și cât mergi până la pasul următor. */
export interface RouteStep {
  type: RouteStepType;
  distance_m: number;
  text: string;
  landmark: string | null;
  point: Point;
  hazard: RouteHazard | null;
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

/** Tokenul rolului curent (pompier/admin), trimis în antetul Authorization. Îl setează AuthProvider. */
let authToken: string | null = null;

export function setAuthToken(token: string | null) {
  authToken = token;
}

function getJson<T>(path: string, signal?: AbortSignal): Promise<T> {
  return request<T>(path, { headers: { Accept: 'application/json' }, signal });
}

function postJson<T>(path: string, body: unknown): Promise<T> {
  return request<T>(path, {
    method: 'POST',
    headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  });
}

async function request<T>(path: string, init: RequestInit): Promise<T> {
  let res: Response;
  const headers = authToken
    ? { ...(init.headers as Record<string, string>), Authorization: `Bearer ${authToken}` }
    : init.headers;
  try {
    res = await fetch(`${API_URL}${path}`, { ...init, headers });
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

// --- Incendiu SIMULAT (demo) ---

export type FireLevel = 'SMOKE' | 'HEAT' | 'FIRE';
export type RoomFireState = 'CLEAR' | FireLevel;

/** Starea focului pe un etaj: răspunsul REST și mesajele de pe /topic/floor/{id}. */
export interface FireState {
  floor_id: number;
  incident_id: number | null;
  status: 'NONE' | 'RUNNING' | 'STOPPED';
  step: number;
  step_seconds: number | null;
  updated_at: string;
  rooms: { id: number; name: string; pos: Point; state: RoomFireState; predicted: boolean }[];
  detectors: { id: number; pos: Point; room_id: number | null; simulated: boolean; state: RoomFireState }[];
  new_events: {
    id: number;
    step: number;
    at: string;
    type: FireLevel;
    room_id: number;
    room_name: string;
    detector_id: number | null;
  }[];
}

/** Suprafața dedusă a camerelor: dreptunghiuri [x, y, lățime, înălțime] în metri (y = latura de jos). */
export interface RoomAreas {
  floor_id: number;
  cell_m: number;
  rooms: { id: number; rects: [number, number, number, number][]; neighbours?: number[] }[];
}

export const fetchFireState = (floorId: number, signal?: AbortSignal) =>
  getJson<FireState>(`/api/fire/state?floorId=${floorId}`, signal);
export const fetchRoomAreas = (floorId: number, signal?: AbortSignal) =>
  getJson<RoomAreas>(`/api/floors/${floorId}/room-areas`, signal);

export const startFire = (floorId: number, roomId: number) =>
  postJson<FireState>('/api/fire/start', { floorId, roomId });
export const stopFire = (floorId: number) => postJson<FireState>('/api/fire/stop', { floorId });
export const resetFire = (floorId: number) => postJson<FireState>('/api/fire/reset', { floorId });

// --- Roluri (DEMO) ---

export type Role = 'OCCUPANT' | 'FIREFIGHTER' | 'ADMIN';

/** Răspunsul de la POST /api/auth/login. */
export interface AuthSession {
  role: Role;
  label: string;
  token: string | null;
  expires_at: string | null;
}

export const login = (role: Role, code?: string) => postJson<AuthSession>('/api/auth/login', { role, code });
export const fetchMe = (signal?: AbortSignal) => getJson<AuthSession>('/api/auth/me', signal);

/** Dispeceratul: etajele cu incendiu (doar pompier și admin). */
export interface DispatchOverview {
  at: string;
  fires: {
    floor_id: number;
    incident_id: number | null;
    status: 'RUNNING' | 'STOPPED';
    step: number;
    burning_rooms: string[];
    affected_rooms: number;
  }[];
}

export const fetchDispatchOverview = (signal?: AbortSignal) =>
  getJson<DispatchOverview>('/api/dispatch/overview', signal);

// --- Rapoartele ocupanților (anonime, neconfirmate) ---

export type ReportType = 'SAFE' | 'NEED_HELP' | 'SMOKE_HERE' | 'ROUTE_BLOCKED';
export type HelpReason = 'TRAPPED' | 'INJURED' | 'REDUCED_MOBILITY' | 'SMOKE_IN_ROOM';

export interface ReportView {
  id: number;
  session_tag: string;
  building_id: number;
  floor_id: number;
  room_id: number | null;
  room_name: string | null;
  pos: Point | null;
  type: ReportType;
  reasons: HelpReason[];
  status: 'UNCONFIRMED';
  at: string;
}

/** Holurile raportate ca blocate pe un etaj (GET /api/occupants/blocked și /topic/floor/{id}/reports). */
export interface BlockedRooms {
  floor_id: number;
  rooms: { room_id: number; room_name: string; reports: number; cost_factor: number; last_at: string }[];
}

/** Ocupanții unei clădiri, pentru dispecerat (/topic/building/{id}/occupants). */
export interface OccupantsUpdate {
  building_id: number;
  at: string;
  report: ReportView | null;
  emergencies: ReportView[];
  safe_count: number;
  hazards: ReportView[];
  /** Fiecare ocupant: starea și ultimul loc cunoscut (pentru punctele de pe plan). */
  occupants?: OccupantView[];
}

export type OccupantStatus = 'SAFE' | 'NEED_HELP' | 'UNKNOWN';

export interface OccupantView {
  session_tag: string;
  status: OccupantStatus;
  floor_id: number | null;
  room_id: number | null;
  room_name: string | null;
  pos: Point | null;
  reasons: HelpReason[];
  since: string;
  last_at: string;
}

/** Ruta de intervenție (GET /api/dispatch/route): de la o intrare până la persoană. */
export interface RescueRoute {
  floor_id: number;
  entry: { kind: 'ENTRANCE' | 'EXIT'; id: number; label: string; block: string | null; pos: Point };
  target: Point;
  length_m: number;
  points: Point[];
}

export type EntryKind = 'ENTRANCE' | 'EXIT';

export function fetchRescueRoute(floorId: number, kind: EntryKind, entryId: number, target: Point, signal?: AbortSignal) {
  const q = new URLSearchParams({
    floorId: String(floorId),
    entryKind: kind,
    entryId: String(entryId),
    x: target[0].toFixed(2),
    y: target[1].toFixed(2),
  });
  return getJson<RescueRoute>(`/api/dispatch/route?${q}`, signal);
}

/** Un incendiu (simulat) din istoric și evenimentele lui, pentru replay. */
export interface Incident {
  id: number;
  floor_id: number;
  origin_room_id: number;
  origin_room: string;
  step_seconds: number;
  status: 'RUNNING' | 'STOPPED' | 'RESET';
  started_at: string;
  ended_at: string | null;
}

export type FireEventRecord = FireState['new_events'][number] & { incident_id: number };

export const fetchIncidents = (floorId: number, signal?: AbortSignal) =>
  getJson<Incident[]>(`/api/fire/incidents?floorId=${floorId}`, signal);
export const fetchIncidentEvents = (incidentId: number, signal?: AbortSignal) =>
  getJson<FireEventRecord[]>(`/api/fire/${incidentId}/events`, signal);

export function sendOccupantReport(
  sessionId: string,
  floorId: number,
  start: RouteStart | null,
  type: ReportType,
  reasons: HelpReason[] = [],
) {
  const place = !start ? {} : 'roomId' in start ? { roomId: start.roomId } : { x: start.x, y: start.y };
  return postJson<ReportView>('/api/occupants/reports', {
    sessionId,
    floorId,
    type,
    ...place,
    ...(reasons.length > 0 ? { reasons } : {}),
  });
}

export const fetchBlocked = (floorId: number, signal?: AbortSignal) =>
  getJson<BlockedRooms>(`/api/occupants/blocked?floorId=${floorId}`, signal);
export const fetchBuildingOccupants = (buildingId: number, signal?: AbortSignal) =>
  getJson<OccupantsUpdate>(`/api/dispatch/buildings/${buildingId}/occupants`, signal);

/** Adresa STOMP a backend-ului (același server ca API-ul, schema ws/wss). */
export const WS_URL = `${API_URL.replace(/^http/, 'ws')}/ws`;

export function errorMessage(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}
