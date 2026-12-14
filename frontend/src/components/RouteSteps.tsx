import type { RouteStep, RouteStepType } from '../api';

/** Săgeata fiecărui tip de pas (decorativă: textul pasului spune deja ce ai de făcut). */
const ICON: Record<RouteStepType, string> = {
  start: '●',
  straight: '↑',
  'slight-left': '↖',
  'turn-left': '←',
  'slight-right': '↗',
  'turn-right': '→',
  'u-turn': '↶',
  arrive: '✓',
};

/** „apoi mergi 12 m” — distanța până la pasul următor, rotunjită la metru. */
export function walkLabel(distanceM: number): string | null {
  if (distanceM <= 0) {
    return null;
  }
  return distanceM < 1 ? 'apoi mergi mai puțin de 1 m' : `apoi mergi ${Math.round(distanceM)} m`;
}

interface Props {
  steps: RouteStep[];
}

/**
 * Instrucțiunile rutei, pas cu pas, ca la un GPS: săgeata virajului, textul (cu reperul: ușă, hol, scară), cât
 * mergi până la pasul următor și cel mai apropiat pericol (SIMULAT) față de direcția de mers.
 */
export default function RouteSteps({ steps }: Props) {
  if (steps.length === 0) {
    return null;
  }
  return (
    <section className="route-steps" aria-labelledby="route-steps-heading">
      <h3 id="route-steps-heading" className="route-steps__title">
        Pașii spre ieșire
      </h3>
      <ol className="route-steps__list">
        {steps.map((s, i) => {
          const walk = walkLabel(s.distance_m);
          return (
            <li key={i} className={`route-step route-step--${s.type}`} data-testid="route-step">
              <span className="route-step__icon" aria-hidden="true">
                {ICON[s.type] ?? '↑'}
              </span>
              <div className="route-step__body">
                <p className="route-step__text">{s.text}</p>
                {walk && <p className="route-step__walk muted">{walk}</p>}
                {s.hazard && (
                  <p className={`route-step__hazard route-step__hazard--${s.hazard.state.toLowerCase()}`}>
                    <span aria-hidden="true">⚠ </span>
                    {s.hazard.text}
                  </p>
                )}
              </div>
            </li>
          );
        })}
      </ol>
    </section>
  );
}
