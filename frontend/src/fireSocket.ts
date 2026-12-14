import { WS_URL, type FireState } from './api';

/**
 * Client STOMP minimal peste WebSocket-ul din browser: se conectează la backend (/ws), se abonează la
 * /topic/floor/{id} și primește starea focului simulat la fiecare pas. Dacă legătura cade, reîncearcă.
 * (Ne trebuie doar CONNECT, SUBSCRIBE și MESSAGE, așa că nu folosim o bibliotecă.)
 */

const NUL = '\u0000';
export const RECONNECT_MS = 3000;

export type SocketStatus = 'connecting' | 'live' | 'offline';

interface Frame {
  command: string;
  headers: Record<string, string>;
  body: string;
}

export function encodeFrame(command: string, headers: Record<string, string>, body = ''): string {
  const lines = Object.entries(headers).map(([k, v]) => `${k}:${v}`);
  return `${command}\n${lines.join('\n')}\n\n${body}${NUL}`;
}

/** Un mesaj WebSocket poate conține unul sau mai multe cadre STOMP (fiecare se termină cu NUL). */
export function decodeFrames(data: string): Frame[] {
  return data
    .split(NUL)
    .map((chunk) => chunk.replace(/^[\r\n]+/, ''))
    .filter((chunk) => chunk.length > 0)
    .map((chunk) => {
      const sep = chunk.indexOf('\n\n');
      const head = sep >= 0 ? chunk.slice(0, sep) : chunk;
      const body = sep >= 0 ? chunk.slice(sep + 2) : '';
      const [command, ...lines] = head.split('\n');
      const headers: Record<string, string> = {};
      for (const line of lines) {
        const i = line.indexOf(':');
        if (i > 0) headers[line.slice(0, i)] = line.slice(i + 1);
      }
      return { command: command.trim(), headers, body };
    });
}

export interface SubscribeOptions {
  url?: string;
  /** Antete pentru cadrul CONNECT (ex. Authorization: Bearer ... pentru topicurile dispeceratului). */
  headers?: Record<string, string>;
}

/**
 * Ascultă mai multe topicuri pe aceeași legătură. {@code onMessage} primește destinația și corpul JSON.
 * Întoarce funcția de oprire (închide legătura, fără reconectare).
 */
export function subscribeTopics(
  topics: string[],
  onMessage: (destination: string, body: unknown) => void,
  onStatus: (s: SocketStatus) => void = () => {},
  options: SubscribeOptions = {},
): () => void {
  const url = options.url ?? WS_URL;
  let ws: WebSocket | null = null;
  let stopped = false;
  let retry: ReturnType<typeof setTimeout> | undefined;

  function connect() {
    onStatus('connecting');
    try {
      ws = new WebSocket(url);
    } catch {
      scheduleRetry();
      return;
    }
    const socket = ws;
    socket.onopen = () => {
      socket.send(
        encodeFrame('CONNECT', { 'accept-version': '1.2', host: 'localhost', 'heart-beat': '0,0', ...options.headers }),
      );
    };
    socket.onmessage = (ev: MessageEvent) => {
      for (const frame of decodeFrames(String(ev.data))) {
        if (frame.command === 'CONNECTED') {
          topics.forEach((t, i) => socket.send(encodeFrame('SUBSCRIBE', { id: `sub-${i}`, destination: t })));
          onStatus('live');
        } else if (frame.command === 'MESSAGE') {
          try {
            onMessage(frame.headers.destination ?? '', JSON.parse(frame.body));
          } catch {
            /* mesaj stricat: îl ignorăm */
          }
        } else if (frame.command === 'ERROR') {
          // Ex. abonare refuzată (rol fără drept): serverul închide legătura; reîncercăm, poate s-a schimbat tokenul.
          onStatus('offline');
        }
      }
    };
    socket.onclose = () => {
      if (stopped) return;
      onStatus('offline');
      scheduleRetry();
    };
    socket.onerror = () => {
      /* urmează onclose */
    };
  }

  function scheduleRetry() {
    if (stopped) return;
    retry = setTimeout(connect, RECONNECT_MS);
  }

  connect();
  return () => {
    stopped = true;
    clearTimeout(retry);
    if (ws && ws.readyState <= 1) ws.close();
  };
}

/** Starea focului de pe un etaj (/topic/floor/{id}). */
export function subscribeFloor(
  floorId: number,
  onState: (s: FireState) => void,
  onStatus: (s: SocketStatus) => void = () => {},
  url: string = WS_URL,
): () => void {
  return subscribeTopics([`/topic/floor/${floorId}`], (_d, body) => onState(body as FireState), onStatus, { url });
}
