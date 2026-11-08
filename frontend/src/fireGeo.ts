import type { EvacRoute, FireState, Point, RoomAreas } from './api';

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
