import { useMemo, type MouseEvent } from 'react';
import type { EvacRoute, FloorPlan, Point, Room } from '../api';
import { clientToPlan, nearest } from '../planCoords';

/** Un click la cel mult atâția metri de eticheta unei camere alege camera, nu un punct oarecare. */
export const ROOM_PICK_RADIUS_M = 1.5;

interface Props {
  plan: FloorPlan;
  /** Ruta de desenat (linie verde animată până la ieșire). */
  route?: EvacRoute | null;
  /** Punctul „sunt aici”, afișat imediat după click, înainte să vină ruta. */
  start?: Point | null;
  /** Click pe plan: camera de lângă click, dacă există, altfel doar punctul. */
  onPick?: (p: Point, room: Room | null) => void;
}

/** Plan 2D: pereți, camere, ieșiri numerotate și, opțional, ruta de evacuare. Coordonate în metri, y în sus. */
export default function FloorPlanPreview({ plan, route, start, onPick }: Props) {
  const [w, h] = plan.size_m ?? [0, 0];

  const wallPath = useMemo(
    () => plan.walls.map(([x1, y1, x2, y2]) => `M${x1} ${h - y1}L${x2} ${h - y2}`).join(''),
    [plan.walls, h],
  );

  if (!w || !h) return null;
  const pad = 1;
  const vb = { x: -pad, y: -pad, width: w + 2 * pad, height: h + 2 * pad };

  function handleClick(e: MouseEvent<SVGSVGElement>) {
    if (!onPick) return;
    const p = clientToPlan(e.currentTarget.getBoundingClientRect(), vb, h, e.clientX, e.clientY);
    if (p[0] < 0 || p[1] < 0 || p[0] > w || p[1] > h) return;
    onPick(p, nearest(plan.rooms, p, ROOM_PICK_RADIUS_M));
  }

  const routePoints = route?.points.map(([x, y]) => `${x},${h - y}`).join(' ');
  const here = route?.start ?? start ?? null;

  return (
    <figure className="plan">
      <svg
        viewBox={`${vb.x} ${vb.y} ${vb.width} ${vb.height}`}
        role="img"
        aria-label={`Planul etajului: ${plan.exits.length} ieșiri`}
        preserveAspectRatio="xMidYMid meet"
        className={onPick ? 'plan__svg--pick' : undefined}
        onClick={handleClick}
      >
        <path d={wallPath} className="plan__walls" vectorEffect="non-scaling-stroke" />
        <g className="plan__rooms" aria-hidden="true">
          {plan.rooms.map((r) => (
            <text key={r.id ?? `${r.name}-${r.pos}`} x={r.pos[0]} y={h - r.pos[1]} className="plan__room">
              {r.name}
            </text>
          ))}
        </g>
        {plan.exits.map((e, i) => (
          <g key={i} className="plan__exit-group">
            <circle cx={e.pos[0]} cy={h - e.pos[1]} r={0.7} className="plan__exit" />
            <text x={e.pos[0]} y={h - e.pos[1]} className="plan__exit-number">
              {i + 1}
            </text>
          </g>
        ))}
        {route && (
          <g data-testid="route">
            <polyline points={routePoints} className="plan__route-casing" />
            <polyline points={routePoints} className="plan__route" />
            <circle cx={route.exit.pos[0]} cy={h - route.exit.pos[1]} r={1.3} className="plan__exit-chosen" />
          </g>
        )}
        {here && (
          <g data-testid="start-marker">
            <circle cx={here[0]} cy={h - here[1]} r={1.2} className="plan__here-pulse" />
            <circle cx={here[0]} cy={h - here[1]} r={0.55} className="plan__here" />
          </g>
        )}
      </svg>
      <figcaption>
        <span className="legend legend--exit" aria-hidden="true" /> Ieșire
        <span className="legend legend--here" aria-hidden="true" /> Sunt aici
        <span className="muted"> · {Math.round(w)} × {Math.round(h)} m</span>
        {onPick && <span className="muted"> · Apasă pe plan unde te afli</span>}
      </figcaption>
    </figure>
  );
}
