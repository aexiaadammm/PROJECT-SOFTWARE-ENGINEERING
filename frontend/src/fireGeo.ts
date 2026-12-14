import type { EvacRoute, FireLevel, FireState, HelpReason, OccupantView, Point, RoomAreas } from './api';

/** Suprafața camerelor, după id: dreptunghiuri [x, y, lățime, înălțime] în metri. */
export type AreaIndex = Map<number, [number, number, number, number][]>;

export function indexAreas(areas: RoomAreas | null): AreaIndex {
  const rooms = Array.isArray(areas?.rooms) ? areas.rooms : [];
  return new Map(rooms.filter((r) => Array.isArray(r.rects)).map((r) => [r.id, r.rects]));
}

/** Răspunsul arată ca o stare a focului? (protecție față de un backend vechi sau un răspuns neașteptat) */
export function isFireState(s: unknown): s is FireState {
  const f = s as FireState | null;
  return !!f && typeof f.status === 'string' && Array.isArray(f.rooms) && Array.isArray(f.detectors);
}

/** Distanța de la P la un dreptunghi (0 dacă e înăuntru). */
export function distToRect(p: Point, [x, y, w, h]: [number, number, number, number]): number {
  const dx = Math.max(x - p[0], 0, p[0] - (x + w));
  const dy = Math.max(y - p[1], 0, p[1] - (y + h));
  return Math.hypot(dx, dy);
}

/** Camera în care cade P (după suprafețe), sau null. */
export function roomAt(areas: AreaIndex, p: Point): number | null {
  for (const [id, rects] of areas) {
    if (rects.some((r) => distToRect(p, r) === 0)) return id;
  }
  return null;
}

/** Camerele prin care trece ruta, în ordinea de pe drum (eșantionat la 25 cm). */
export function roomsAlong(areas: AreaIndex, points: Point[], step = 0.25): number[] {
  const out: number[] = [];
  for (let i = 1; i < points.length; i++) {
    const [a, b] = [points[i - 1], points[i]];
    const n = Math.max(1, Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) / step));
    for (let s = 0; s <= n; s++) {
      const id = roomAt(areas, [a[0] + ((b[0] - a[0]) * s) / n, a[1] + ((b[1] - a[1]) * s) / n]);
      if (id !== null && !out.includes(id)) out.push(id);
    }
  }
  return out;
}

/**
 * Cea mai apropiată cameră cu foc față de P, în linie dreaptă (până la marginea suprafeței ei; dacă nu avem
 * suprafața, până la etichetă). null dacă nu arde nimic.
 */
export function nearestFire(
  fire: FireState | null,
  areas: AreaIndex,
  p: Point,
): { roomId: number; name: string; distM: number } | null {
  let best: { roomId: number; name: string; distM: number } | null = null;
  for (const r of fire?.rooms ?? []) {
    if (r.state !== 'FIRE') continue;
    const rects = areas.get(r.id);
    const d =
      rects && rects.length > 0
        ? Math.min(...rects.map((rect) => distToRect(p, rect)))
        : Math.hypot(r.pos[0] - p[0], r.pos[1] - p[1]);
    if (!best || d < best.distM) best = { roomId: r.id, name: r.name, distM: d };
  }
  return best;
}

/** Ruta s-a schimbat (altă ieșire sau alt drum)? */
export function routeChanged(a: EvacRoute | null, b: EvacRoute | null): boolean {
  if (!a || !b) return a !== b;
  return a.exit.id !== b.exit.id || JSON.stringify(a.points) !== JSON.stringify(b.points);
}

/** Semnătura stării camerelor: se schimbă doar când o cameră își schimbă starea. */
export function fireKey(fire: FireState | null): string {
  if (!fire) return '';
  return fire.rooms
    .filter((r) => r.state !== 'CLEAR')
    .map((r) => `${r.id}:${r.state}`)
    .join(',');
}

/**
 * De ce s-a schimbat drumul: camerele de pe drumul vechi care acum ard (sau, dacă nu arde niciuna, au fum sau
 * căldură). Lista e goală dacă drumul vechi nu trecea prin nicio cameră atinsă. Camera de start nu se ia în
 * calcul.
 */
export function blockedOnOldRoute(
  old: EvacRoute,
  fire: FireState | null,
  areas: AreaIndex,
): { level: 'FIRE' | 'SMOKE'; names: string[] } {
  // Camera din care pleci nu „blochează” drumul: ruta te scoate din ea oricum.
  const startRoom = old.points.length > 0 ? roomAt(areas, old.points[0]) : null;
  const along = roomsAlong(areas, old.points).filter((id) => id !== startRoom);
  const byId = new Map((fire?.rooms ?? []).map((r) => [r.id, r]));
  const hit = (levels: string[]) =>
    along
      .map((id) => byId.get(id))
      .filter((r) => r && levels.includes(r.state))
      .map((r) => r!.name);
  const burning = hit(['FIRE']);
  if (burning.length > 0) return { level: 'FIRE', names: burning };
  return { level: 'SMOKE', names: hit(['SMOKE', 'HEAT']) };
}

// --- Dispecerat: replay, predicție, direcția de extindere, urgență ---

/** Vecinii camerelor (din room-areas). */
export type Neighbours = Map<number, number[]>;

export function indexNeighbours(areas: RoomAreas | null): Neighbours {
  const rooms = Array.isArray(areas?.rooms) ? areas.rooms : [];
  return new Map(rooms.map((r) => [r.id, Array.isArray(r.neighbours) ? r.neighbours : []]));
}

/** Starea camerelor după evenimentele de până la pasul dat (inclusiv). Ultimul eveniment al camerei câștigă. */
export function replayLevels(
  events: { step: number; id: number; room_id: number; type: FireLevel }[],
  step: number,
): Map<number, FireLevel> {
  const levels = new Map<number, FireLevel>();
  [...events]
    .sort((a, b) => a.step - b.step || a.id - b.id)
    .filter((e) => e.step <= step)
    .forEach((e) => levels.set(e.room_id, e.type));
  return levels;
}

/** Ca în backend (FireSpread.predicted): camerele încă neatinse, vecine cu o cameră atinsă. */
export function predictedRooms(levels: Map<number, unknown>, neighbours: Neighbours): Set<number> {
  const out = new Set<number>();
  for (const room of levels.keys()) {
    for (const n of neighbours.get(room) ?? []) if (!levels.has(n)) out.add(n);
  }
  return out;
}

/** Săgețile de extindere: din fiecare cameră atinsă spre vecinii încă neatinși (predicție). */
export function spreadArrows(
  levels: Map<number, unknown>,
  neighbours: Neighbours,
  positions: Map<number, Point>,
): { from: Point; to: Point; fromId: number; toId: number }[] {
  const out: { from: Point; to: Point; fromId: number; toId: number }[] = [];
  for (const room of levels.keys()) {
    for (const n of neighbours.get(room) ?? []) {
      const a = positions.get(room);
      const b = positions.get(n);
      if (!levels.has(n) && a && b) out.push({ from: a, to: b, fromId: room, toId: n });
    }
  }
  return out;
}

/** O stare a focului reconstruită din evenimente (pentru replay), în forma folosită de plan. */
export function replayFireState(
  base: { floor_id: number; rooms: { id: number; name: string; pos: Point }[] },
  levels: Map<number, FireLevel>,
  neighbours: Neighbours,
  step: number,
): FireState {
  const predicted = predictedRooms(levels, neighbours);
  return {
    floor_id: base.floor_id,
    incident_id: null,
    status: 'RUNNING',
    step,
    step_seconds: null,
    updated_at: '',
    rooms: base.rooms.map((r) => ({ ...r, state: levels.get(r.id) ?? 'CLEAR', predicted: predicted.has(r.id) })),
    detectors: [],
    new_events: [],
  };
}

const REASON_WEIGHT: Record<HelpReason, number> = { TRAPPED: 3, INJURED: 3, REDUCED_MOBILITY: 2, SMOKE_IN_ROOM: 2 };
const ROOM_WEIGHT: Record<string, number> = { FIRE: 10, HEAT: 6, SMOKE: 3 };

/**
 * Cât de urgentă e o cerere: camera persoanei (foc > căldură > fum), plus motivele (blocat / rănit cântăresc mai
 * mult decât mobilitate redusă / fum). Lista se sortează după urgență, apoi după distanța până la foc, apoi după
 * vechime.
 */
export function urgency(o: Pick<OccupantView, 'reasons' | 'room_id'>, fire: FireState | null): number {
  const roomState = fire?.rooms.find((r) => r.id === o.room_id)?.state ?? 'CLEAR';
  return (ROOM_WEIGHT[roomState] ?? 0) + o.reasons.reduce((s, r) => s + REASON_WEIGHT[r], 1);
}

export function sortEmergencies<T extends Pick<OccupantView, 'reasons' | 'room_id' | 'pos' | 'since' | 'floor_id'>>(
  people: T[],
  fire: FireState | null,
  areas: AreaIndex,
): (T & { urgency: number; fireDistM: number | null })[] {
  return people
    .map((p) => {
      const sameFloor = fire && p.floor_id === fire.floor_id;
      const near = sameFloor && p.pos ? nearestFire(fire, areas, p.pos) : null;
      return { ...p, urgency: urgency(p, sameFloor ? fire : null), fireDistM: near ? near.distM : null };
    })
    .sort(
      (a, b) =>
        b.urgency - a.urgency ||
        (a.fireDistM ?? Infinity) - (b.fireDistM ?? Infinity) ||
        a.since.localeCompare(b.since),
    );
}
