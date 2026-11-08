import { useMemo, type MouseEvent } from 'react';
import type { EvacRoute, FireState, FloorPlan, OccupantStatus, Point, Room } from '../api';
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
  /** Dispecerat: ocupanții ca puncte (verde = în siguranță, roșu = cer ajutor, gri = necunoscut). */
  people?: PlanPerson[];
  selectedPerson?: string | null;
  onPersonClick?: (id: string) => void;
  /** Dispecerat: direcția de extindere a focului (predicție), de la o cameră atinsă spre vecina ei. */
  arrows?: { from: Point; to: Point }[];
  /** Dispecerat: ruta de intervenție (altă culoare decât evacuarea) și intrarea de unde pornește. */
  rescue?: Point[] | null;
  /** Dispecerat: arată intrările pentru pompieri marcate în plan. */
  showEntrances?: boolean;
  /** Legenda ocupantului sub plan (dispeceratul are legenda lui). */
  caption?: boolean;
}

export interface PlanPerson {
  id: string;
  pos: Point;
  status: OccupantStatus;
  label: string;
}

/** Săgeata se oprește puțin înainte de etichete, ca să nu le acopere. */
function shorten(a: Point, b: Point, by: number): [Point, Point] {
  const d = Math.hypot(b[0] - a[0], b[1] - a[1]);
  if (d < 2 * by + 0.1) return [a, b];
  const ux = (b[0] - a[0]) / d;
  const uy = (b[1] - a[1]) / d;
  return [
    [a[0] + ux * by, a[1] + uy * by],
    [b[0] - ux * by, b[1] - uy * by],
  ];
}

const FIRE_CLASS = { SMOKE: 'smoke', HEAT: 'heat', FIRE: 'fire' } as const;

const routeKey = (r: EvacRoute) => `${r.exit.id}:${r.points.join(';')}`;

/**
 * Plan 2D: pereți, camere colorate după focul simulat, ieșiri numerotate și ruta de evacuare.
 * Coordonate în metri, y în sus.
 */
export default function FloorPlanPreview({
  plan,
  route,
  previousRoute,
  start,
  fire,
  areas,
  blocked,
  onPick,
  people,
  selectedPerson,
  onPersonClick,
  arrows,
  rescue,
  showEntrances,
  caption = true,
}: Props) {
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
        {arrows && arrows.length > 0 && (
          <g className="plan__arrows" data-testid="spread-arrows">
            <defs>
              <marker id="spread-head" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="5" markerHeight="5" orient="auto-start-reverse">
                <path d="M0 0L10 5L0 10z" className="plan__arrow-head" />
              </marker>
            </defs>
            {arrows.map((a, i) => {
              const [p, q] = shorten(a.from, a.to, 0.9);
              return (
                <line key={i} x1={p[0]} y1={h - p[1]} x2={q[0]} y2={h - q[1]} className="plan__arrow" markerEnd="url(#spread-head)" />
              );
            })}
          </g>
        )}
        {showEntrances &&
          plan.entrances.map((e, i) => (
            <g key={`ent-${i}`} className="plan__entrance-group">
              <rect x={e.pos[0] - 0.6} y={h - e.pos[1] - 0.6} width={1.2} height={1.2} className="plan__entrance" />
              <text x={e.pos[0]} y={h - e.pos[1]} className="plan__entrance-label">
                I{i + 1}
              </text>
            </g>
          ))}
        {rescue && rescue.length > 1 && (
          <g data-testid="rescue-route">
            <polyline points={rescue.map(([x, y]) => `${x},${h - y}`).join(' ')} className="plan__rescue-casing" />
            <polyline points={rescue.map(([x, y]) => `${x},${h - y}`).join(' ')} className="plan__rescue" />
            <circle cx={rescue[0][0]} cy={h - rescue[0][1]} r={0.9} className="plan__rescue-start" />
          </g>
        )}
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
        {people && people.length > 0 && (
          <g className="plan__people">
            {people.map((p) => (
              <circle
                key={p.id}
                cx={p.pos[0]}
                cy={h - p.pos[1]}
                r={p.id === selectedPerson ? 0.75 : 0.55}
                className={`plan__person plan__person--${p.status.toLowerCase()}${p.id === selectedPerson ? ' plan__person--selected' : ''}`}
                data-testid={`person-${p.id}`}
                role={onPersonClick ? 'button' : undefined}
                aria-label={p.label}
                onClick={(e) => {
                  e.stopPropagation();
                  onPersonClick?.(p.id);
                }}
              >
                <title>{p.label}</title>
              </circle>
            ))}
          </g>
        )}
        {here && (
          <g data-testid="start-marker">
            <circle cx={here[0]} cy={h - here[1]} r={1.2} className="plan__here-pulse" />
            <circle cx={here[0]} cy={h - here[1]} r={0.55} className="plan__here" />
          </g>
        )}
      </svg>
      <figcaption hidden={!caption}>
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
