import type { FireState } from '../api';

/** WebSocket fals pentru teste: reține ce trimite pagina și lasă testul să „primească” cadre STOMP. */
export class FakeWebSocket {
  static instances: FakeWebSocket[] = [];

  readyState = 0;
  sent: string[] = [];
  onopen: (() => void) | null = null;
  onmessage: ((ev: { data: string }) => void) | null = null;
  onclose: (() => void) | null = null;
  onerror: (() => void) | null = null;

  constructor(readonly url: string) {
    FakeWebSocket.instances.push(this);
  }

  send(data: string) {
    this.sent.push(data);
  }

  close() {
    this.readyState = 3;
    this.onclose?.();
  }

  // --- folosite de teste ---

  open() {
    this.readyState = 1;
    this.onopen?.();
  }

  receive(data: string) {
    this.onmessage?.({ data });
  }

  /** Conexiune completă: open + CONNECTED (pagina trimite apoi SUBSCRIBE). */
  connect() {
    this.open();
    this.receive('CONNECTED\nversion:1.2\n\n\u0000');
  }

  /** Un mesaj pe topicul etajului. */
  push(state: FireState) {
    this.receive(
      `MESSAGE\ndestination:/topic/floor/${state.floor_id}\ncontent-type:application/json\nsubscription:sub-0\n\n${JSON.stringify(state)}\u0000`,
    );
  }

  /** Un mesaj JSON oarecare pe o destinație. */
  pushTo(destination: string, body: unknown) {
    this.receive(`MESSAGE\ndestination:${destination}\ncontent-type:application/json\n\n${JSON.stringify(body)}\u0000`);
  }

  /** Închidere venită de la server (rețea căzută). */
  drop() {
    this.readyState = 3;
    this.onclose?.();
  }

  static last(): FakeWebSocket {
    const ws = FakeWebSocket.instances[FakeWebSocket.instances.length - 1];
    if (!ws) throw new Error('niciun WebSocket deschis');
    return ws;
  }
}
