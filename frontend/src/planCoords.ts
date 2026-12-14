import type { Point } from './api';

export interface ViewBox {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface Rect {
  left: number;
  top: number;
  width: number;
  height: number;
}

/**
 * Click pe SVG → punct pe plan, în metri. SVG-ul folosește preserveAspectRatio="xMidYMid meet" (planul e
 * centrat și scalat uniform) și y-ul desenului e întors: y_plan = înălțimea planului − y_svg.
 */
export function clientToPlan(rect: Rect, vb: ViewBox, planHeight: number, clientX: number, clientY: number): Point {
  const scale = Math.min(rect.width / vb.width, rect.height / vb.height);
  const offsetX = (rect.width - vb.width * scale) / 2;
  const offsetY = (rect.height - vb.height * scale) / 2;
  const svgX = vb.x + (clientX - rect.left - offsetX) / scale;
  const svgY = vb.y + (clientY - rect.top - offsetY) / scale;
  return [svgX, planHeight - svgY];
}

/** Cea mai apropiată poziție din listă, dacă e la cel mult `maxDist` metri. */
export function nearest<T extends { pos: Point }>(items: T[], p: Point, maxDist: number): T | null {
  let best: T | null = null;
  let bestD = maxDist;
  for (const it of items) {
    const d = Math.hypot(it.pos[0] - p[0], it.pos[1] - p[1]);
    if (d <= bestD) {
      best = it;
      bestD = d;
    }
  }
  return best;
}
