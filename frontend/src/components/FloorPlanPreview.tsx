import { useMemo } from 'react';
import type { FloorPlan } from '../api';

/** Plan 2D simplu: pereți + ieșiri (verde). Coordonatele sunt în metri, cu y în sus. */
export default function FloorPlanPreview({ plan }: { plan: FloorPlan }) {
  const [w, h] = plan.size_m ?? [0, 0];

  const wallPath = useMemo(
    () => plan.walls.map(([x1, y1, x2, y2]) => `M${x1} ${h - y1}L${x2} ${h - y2}`).join(''),
    [plan.walls, h],
  );

  if (!w || !h) return null;
  const pad = 1;

  return (
    <figure className="plan">
      <svg
        viewBox={`${-pad} ${-pad} ${w + 2 * pad} ${h + 2 * pad}`}
        role="img"
        aria-label={`Planul etajului: ${plan.exits.length} ieșiri`}
        preserveAspectRatio="xMidYMid meet"
      >
        <path d={wallPath} className="plan__walls" vectorEffect="non-scaling-stroke" />
        {plan.exits.map((e, i) => (
          <circle key={i} cx={e.pos[0]} cy={h - e.pos[1]} r={0.7} className="plan__exit" />
        ))}
      </svg>
      <figcaption>
        <span className="legend legend--exit" aria-hidden="true" /> Ieșire
        <span className="muted"> · {Math.round(w)} × {Math.round(h)} m</span>
      </figcaption>
    </figure>
  );
}
