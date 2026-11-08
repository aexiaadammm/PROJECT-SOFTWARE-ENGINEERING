/**
 * Id-ul anonim al ocupantului: un UUID aleator, ținut doar în tab-ul curent (sessionStorage). Nu conține date
 * personale; backend-ul îl folosește ca să știe că „Sunt în siguranță” vine de la același om care a cerut ajutor.
 */

const KEY = 'fireevac.occupant-id';

function randomUuid(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') return crypto.randomUUID();
  // crypto.randomUUID cere context sigur (https sau localhost); pe un IP din rețea locală folosim getRandomValues.
  const b = new Uint8Array(16);
  crypto.getRandomValues(b);
  b[6] = (b[6] & 0x0f) | 0x40;
  b[8] = (b[8] & 0x3f) | 0x80;
  const h = [...b].map((x) => x.toString(16).padStart(2, '0')).join('');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}

let memory: string | null = null;

export function occupantId(): string {
  try {
    const saved = sessionStorage.getItem(KEY);
    if (saved) return saved;
    const id = randomUuid();
    sessionStorage.setItem(KEY, id);
    return id;
  } catch {
    // Fără sessionStorage: același id cât timp e deschisă pagina.
    memory ??= randomUuid();
    return memory;
  }
}
