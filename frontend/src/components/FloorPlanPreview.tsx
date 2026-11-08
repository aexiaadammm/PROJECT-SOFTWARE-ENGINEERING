import { useMemo, type MouseEvent } from 'react';
import type { EvacRoute, FireState, FloorPlan, Point, Room } from '../api';
import type { AreaIndex } from '../fireGeo';
import { clientToPlan, nearest } from '../planCoords';

/** Un click la cel mult atâția metri de eticheta unei camere alege camera, nu un punct oarecare. */
export const ROOM_PICK_RADIUS_M = 1.5;
/** Fără suprafața camerei, starea se arată ca un disc de această rază în jurul etichetei. */
const FALLBACK_RADIUS_M = 1.5;

interface Props {
  plan: FloorPlan;
  /** Ruta de desenat (linie verde animată până la ieșire). */
  route?: EvacRoute | null;
  /** Ruta de dinainte, când focul a schimbat drumul: se estompează în timp ce noua rută se „desenează”. */
  previousRoute?: EvacRoute | null;
  /** Punctul „sunt aici”, afișat imediat după click, înainte să vină ruta. */
  start?: Point | null;
  /** Starea focului SIMULAT: camerele se colorează după ea. */
  fire?: FireState | null;
  /** Suprafețele camerelor (GET /api/floors/{id}/room-areas). */
  areas?: AreaIndex;
  /** Camerele (holurile) raportate de ocupanți ca „drum blocat” (neconfirmat). */
  blocked?: number[];
  /** Click pe plan: camera de lângă click, dacă există, altfel doar punctul. */
  onPick?: (p: Point, room: Room | null) => void;
}

const FIRE_CLASS = { SMOKE: 'smoke', HEAT: 'heat', FIRE: 'fire' } as const;

const routeKey = (r: EvacRoute) => `${r.exit.id}:${r.points.join(';')}`;

/**
 * Plan 2D: pereți, camere colorate după focul simulat, ieșiri numerotate și ruta de evacuare.
 * Coordonate în metri, y în sus.
 */
export default function FloorPlanPreview({ plan, route, previousRoute, start, fire, areas, blocked, onPick }: Props) {
  const [w, h] = plan.size_m ?? [0, 0];

  const wallPath = useMemo(
    () => plan.walls.map(([x1, y1, x2, y2]) => `M${x1} ${h - y1}L${x2} ${h - y2}`).join(''),
    [plan.walls, h],
  );

  /** Conturul fiecărei camere, ca path SVG (dreptunghiurile unite într-un singur path). */
  const roomPaths = useMemo(() => {
    const out = new Map<number, string>();
    for (const [id, rects] of areas ?? []) {
      out.set(id, rects.map(([x, y, rw, rh]) => `M${x} ${h - y - rh}h${rw}v${rh}h${-rw}z`).join(''));
    }
    return out;
  }, [areas, h]);

  if (!w || !h) return null;
  const pad = 1;
  const vb = { x: -pad, y: -pad, width: w + 2 * pad, height: h + 2 * pad };

  function handleClick(e: MouseEvent<SVGSVGElement>) {
    if (!onPick) return;
    const p = clientToPlan(e.currentTarget.getBoundingClientRect(), vb, h, e.clientX, e.clientY);
    if (p[0] < 0 || p[1] < 0 || p[0] > w || p[1] > h) return;
    onPick(p, nearest(plan.rooms, p, ROOM_PICK_RADIUS_M));
  }

  const toPoints = (r: EvacRoute) => r.points.map(([x, y]) => `${x},${h - y}`).join(' ');
  const here = route?.start ?? start ?? null;
  const affected = (fire?.rooms ?? []).filter((r) => r.state !== 'CLEAR' || r.predicted);
  const showFire = !!fire && fire.status !== 'NONE';
  const fresh = !!route && !!previousRoute;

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
        {showFire && (
          <g className="plan__fire-layer" data-testid="fire-layer">
            {affected.map((r) => {
              const cls =
                r.state === 'CLEAR' ? 'plan__fire plan__fire--predicted' : `plan__fire plan__fire--${FIRE_CLASS[r.state]}`;
              const d = roomPaths.get(r.id);
              const common = {
                className: cls,
                'data-testid': `fire-room-${r.id}`,
                'data-state': r.state === 'CLEAR' ? 'PREDICTED' : r.state,
              };
              return d ? (
                <path key={r.id} d={d} {...common} />
              ) : (
                <circle key={r.id} cx={r.pos[0]} cy={h - r.pos[1]} r={FALLBACK_RADIUS_M} {...common} />
              );
            })}
          </g>
        )}
        {blocked && blocked.length > 0 && (
          <g className="plan__blocked-layer">
            <defs>
              <pattern id="blocked-hatch" width="0.6" height="0.6" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
                <rect width="0.6" height="0.6" className="plan__blocked-bg" />
                <line x1="0" y1="0" x2="0" y2="0.6" className="plan__blocked-line" />
              </pattern>
            </defs>
            {blocked.map((id) => {
              const d = roomPaths.get(id);
              const room = plan.rooms.find((r) => r.id === id);
              const common = { className: 'plan__blocked', 'data-testid': `blocked-room-${id}`, fill: 'url(#blocked-hatch)' };
              if (d) return <path key={id} d={d} {...common} />;
              return room ? (
                <circle key={id} cx={room.pos[0]} cy={h - room.pos[1]} r={FALLBACK_RADIUS_M} {...common} />
              ) : null;
            })}
          </g>
        )}
        <path d={wallPath} className="plan__walls" vectorEffect="non-scaling-stroke" />
        <g className="plan__rooms" aria-hidden="true">
          {plan.rooms.map((r) => (
            <text key={r.id ?? `${r.name}-${r.pos}`} x={r.pos[0]} y={h - r.pos[1]} className="plan__room">
              {r.name}
            </text>
          ))}
        </g>
        {showFire && (
          <g aria-hidden="true">
            {fire!.detectors.map((d) => (
              <circle
                key={d.id}
                cx={d.pos[0] + 0.6}
                cy={h - d.pos[1] - 0.6}
                r={0.22}
                className={`plan__detector plan__detector--${d.state.toLowerCase()}`}
              />
            ))}
          </g>
        )}
        {plan.exits.map((e, i) => (
          <g key={i} className="plan__exit-group">
            <circle cx={e.pos[0]} cy={h - e.pos[1]} r={0.7} className="plan__exit" />
            <text x={e.pos[0]} y={h - e.pos[1]} className="plan__exit-number">
              {i + 1}
            </text>
          </g>
        ))}
        {previousRoute && route && routeKey(previousRoute) !== routeKey(route) && (
          <polyline points={toPoints(previousRoute)} className="plan__route-old" data-testid="old-route" />
        )}
        {route && (
          <g key={routeKey(route)} data-testid="route" className={fresh ? 'plan__route-group--fresh' : undefined}>
            <polyline points={toPoints(route)} className="plan__route-casing" />
            {fresh && <polyline points={toPoints(route)} pathLength={1} className="plan__route-reveal" />}
            <polyline points={toPoints(route)} className="plan__route" />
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
        {showFire && (
          <>
            <span className="legend legend--smoke" aria-hidden="true" /> Fum
            <span className="legend legend--heat" aria-hidden="true" /> Căldură
            <span className="legend legend--fire" aria-hidden="true" /> Foc
            <span className="legend legend--predicted" aria-hidden="true" /> Predicție
          </>
        )}
        {blocked && blocked.length > 0 && (
          <>
            <span className="legend legend--blocked" aria-hidden="true" /> Drum blocat (raportat, neconfirmat)
          </>
        )}
        <span className="muted"> · {Math.round(w)} × {Math.round(h)} m</span>
        {onPick && <span className="muted"> · Apasă pe plan unde te afli</span>}
      </figcaption>
    </figure>
  );
}
