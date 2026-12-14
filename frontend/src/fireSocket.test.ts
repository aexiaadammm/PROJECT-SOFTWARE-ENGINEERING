import { decodeFrames, encodeFrame, RECONNECT_MS, subscribeFloor, subscribeTopics } from './fireSocket';
import { FakeWebSocket } from './test/fakeWebSocket';
import { fireState } from './test/fixtures';

describe('STOMP', () => {
  it('codifică și decodifică un cadru', () => {
    const raw = encodeFrame('SEND', { destination: '/x' }, '{"a":1}');
    expect(raw).toBe('SEND\ndestination:/x\n\n{"a":1}\u0000');
    expect(decodeFrames(raw)).toEqual([{ command: 'SEND', headers: { destination: '/x' }, body: '{"a":1}' }]);
  });

  it('desparte mai multe cadre și ignoră heart-beat-urile', () => {
    const frames = decodeFrames('\nCONNECTED\nversion:1.2\n\n\u0000\nMESSAGE\na:b:c\n\nx\u0000');
    expect(frames.map((f) => f.command)).toEqual(['CONNECTED', 'MESSAGE']);
    expect(frames[1].headers).toEqual({ a: 'b:c' });
  });
});

describe('subscribeFloor', () => {
  it('se conectează, se abonează la etaj și livrează starea', () => {
    const onState = vi.fn();
    const onStatus = vi.fn();
    const stop = subscribeFloor(10, onState, onStatus, 'ws://test/ws');
    const ws = FakeWebSocket.last();

    expect(ws.url).toBe('ws://test/ws');
    ws.connect();
    expect(ws.sent[0]).toMatch(/^CONNECT\naccept-version:1\.2/);
    expect(ws.sent[1]).toContain('SUBSCRIBE\nid:sub-0\ndestination:/topic/floor/10');
    expect(onStatus).toHaveBeenLastCalledWith('live');

    ws.push(fireState({ 101: 'SMOKE' }));
    expect(onState).toHaveBeenCalledWith(expect.objectContaining({ floor_id: 10, status: 'RUNNING' }));
    stop();
  });

  it('reîncearcă după ce legătura cade, dar nu după oprire', () => {
    vi.useFakeTimers();
    try {
      const onStatus = vi.fn();
      const stop = subscribeFloor(10, vi.fn(), onStatus, 'ws://test/ws');
      FakeWebSocket.last().connect();

      FakeWebSocket.last().drop();
      expect(onStatus).toHaveBeenLastCalledWith('offline');
      vi.advanceTimersByTime(RECONNECT_MS);
      expect(FakeWebSocket.instances).toHaveLength(2);

      stop();
      vi.advanceTimersByTime(RECONNECT_MS * 3);
      expect(FakeWebSocket.instances).toHaveLength(2);
    } finally {
      vi.useRealTimers();
    }
  });

  it('mai multe topicuri pe o legătură, cu antete la CONNECT', () => {
    const onMessage = vi.fn();
    const stop = subscribeTopics(['/topic/a', '/topic/b'], onMessage, undefined, {
      url: 'ws://test/ws',
      headers: { Authorization: 'Bearer tok' },
    });
    const ws = FakeWebSocket.last();
    ws.connect();

    expect(ws.sent[0]).toContain('Authorization:Bearer tok');
    expect(ws.sent.slice(1).map((f) => f.split('\n')[2])).toEqual(['destination:/topic/a', 'destination:/topic/b']);
    ws.receive('MESSAGE\ndestination:/topic/b\n\n{"x":1}\u0000');
    expect(onMessage).toHaveBeenCalledWith('/topic/b', { x: 1 });
    stop();
  });
});
