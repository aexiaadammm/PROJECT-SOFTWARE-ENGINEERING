import { useState } from 'react';
import { errorMessage, sendOccupantReport, type HelpReason, type ReportType, type RouteStart } from '../api';
import { occupantId } from '../occupantSession';

export const HELP_REASONS: { reason: HelpReason; label: string }[] = [
  { reason: 'TRAPPED', label: 'Sunt blocat' },
  { reason: 'INJURED', label: 'Sunt rănit' },
  { reason: 'REDUCED_MOBILITY', label: 'Mobilitate redusă' },
  { reason: 'SMOKE_IN_ROOM', label: 'Fum în cameră' },
];

const SENT_LABEL: Record<ReportType, string> = {
  SAFE: 'Ai anunțat că ești în siguranță',
  NEED_HELP: 'Cererea de ajutor a fost trimisă dispeceratului',
  SMOKE_HERE: 'Ai raportat fum',
  ROUTE_BLOCKED: 'Ai raportat drum blocat',
};

interface Props {
  floorId: number;
  /** Unde e omul (camera sau punctul „sunt aici”); null dacă n-a ales încă. */
  start: RouteStart | null;
  /** Cum se numește locul, pentru confirmare (ex. „HOL RECEPTIE”). */
  placeLabel: string | null;
}

/**
 * Bara ocupantului în timpul unui incendiu: „Sunt în siguranță”, „Am nevoie de ajutor” (cu motive rapide) și
 * „Raportează” (fum aici / drum blocat). Rapoartele sunt anonime și neconfirmate.
 */
export default function OccupantActions({ floorId, start, placeLabel }: Props) {
  const [panel, setPanel] = useState<'help' | 'report' | null>(null);
  const [reasons, setReasons] = useState<HelpReason[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [sent, setSent] = useState<{ type: ReportType; place: string | null; at: Date; reasons: HelpReason[] } | null>(
    null,
  );

  async function send(type: ReportType, why: HelpReason[] = []) {
    setBusy(true);
    setError(null);
    try {
      await sendOccupantReport(occupantId(), floorId, start, type, why);
      setSent({ type, place: type === 'SAFE' ? null : placeLabel, at: new Date(), reasons: why });
      setPanel(null);
      setReasons([]);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  }

  const needPlace = !start;
  const toggle = (r: HelpReason) => setReasons((cur) => (cur.includes(r) ? cur.filter((x) => x !== r) : [...cur, r]));

  return (
    <section className="occupant-bar" aria-label="Acțiuni în caz de incendiu">
      {panel === 'help' && (
        <div className="occupant-bar__panel" role="group" aria-label="Ce s-a întâmplat?">
          <p className="occupant-bar__question">Ce s-a întâmplat? (alege oricâte)</p>
          <div className="occupant-bar__chips">
            {HELP_REASONS.map((h) => (
              <button
                key={h.reason}
                type="button"
                className="chip"
                aria-pressed={reasons.includes(h.reason)}
                onClick={() => toggle(h.reason)}
              >
                {h.label}
              </button>
            ))}
          </div>
          <button type="button" className="btn btn--danger btn--big" disabled={busy} onClick={() => send('NEED_HELP', reasons)}>
            Trimite cererea de ajutor
          </button>
        </div>
      )}
      {panel === 'report' && (
        <div className="occupant-bar__panel" role="group" aria-label="Ce raportezi?">
          <p className="occupant-bar__question">Ce vezi {placeLabel ? `în ${placeLabel}` : 'aici'}?</p>
          <div className="occupant-bar__chips">
            <button type="button" className="chip" disabled={busy} onClick={() => send('SMOKE_HERE')}>
              Fum aici
            </button>
            <button type="button" className="chip" disabled={busy} onClick={() => send('ROUTE_BLOCKED')}>
              Drum blocat
            </button>
          </div>
        </div>
      )}

      {needPlace && (
        <p className="occupant-bar__hint">
          Ca să poți cere ajutor sau raporta, alege camera din listă sau apasă pe plan unde ești.
        </p>
      )}
      {error && (
        <p className="notice" role="alert">
          {error}
        </p>
      )}
      {sent && !error && (
        <p className="occupant-bar__sent" role="status">
          {SENT_LABEL[sent.type]}
          {sent.place ? ` (${sent.place})` : ''} · {sent.at.toLocaleTimeString('ro-RO', { hour12: false })}
          {sent.type !== 'SAFE' && ' · neconfirmat'}
        </p>
      )}

      <div className="occupant-bar__buttons">
        <button type="button" className="btn btn--safe btn--big" disabled={busy} onClick={() => send('SAFE')}>
          Sunt în siguranță
        </button>
        <button
          type="button"
          className="btn btn--danger btn--big"
          disabled={busy || needPlace}
          aria-expanded={panel === 'help'}
          onClick={() => setPanel(panel === 'help' ? null : 'help')}
        >
          Am nevoie de ajutor
        </button>
        <button
          type="button"
          className="btn btn--big"
          disabled={busy || needPlace}
          aria-expanded={panel === 'report'}
          onClick={() => setPanel(panel === 'report' ? null : 'report')}
        >
          Raportează
        </button>
      </div>
      <p className="occupant-bar__privacy">Anonim: se trimit doar locul, ora și tipul mesajului.</p>
    </section>
  );
}
