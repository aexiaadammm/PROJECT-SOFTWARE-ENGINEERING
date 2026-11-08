import type { HelpReason } from './api';
import {
  blockedOnOldRoute,
  distToRect,
  fireKey,
  indexAreas,
  nearestFire,
  predictedRooms,
  replayLevels,
  roomAt,
  roomsAlong,
  routeChanged,
  sortEmergencies,
  spreadArrows,
} from './fireGeo';
import { areasFloor10, fireState, routeFrom103ToExit2, routeFrom103ViaHol } from './test/fixtures';

const areas = indexAreas(areasFloor10);

describe('fireGeo', () => {
  it('distanța până la un dreptunghi', () => {
    expect(distToRect([5, 3], [3, 1, 4, 4])).toBe(0);
    expect(distToRect([8, 6], [3, 1, 4, 4])).toBeCloseTo(Math.SQRT2);
    expect(distToRect([1, 3], [3, 1, 4, 4])).toBe(2);
  });

  it('găsește camera unui punct și camerele de pe o rută', () => {
    expect(roomAt(areas, [5, 3])).toBe(101);
    expect(roomAt(areas, [1, 1])).toBeNull();
    expect(roomsAlong(areas, routeFrom103ViaHol.points)).toEqual([103, 101]);
    expect(roomsAlong(areas, routeFrom103ToExit2.points)).toEqual([103]);
  });

  it('cel mai apropiat foc, în linie dreaptă', () => {
    expect(nearestFire(fireState({ 102: 'SMOKE' }), areas, [8, 6])).toBeNull();
    const f = nearestFire(fireState({ 101: 'FIRE', 102: 'FIRE' }), areas, [8, 6]);
    expect(f).toEqual({ roomId: 101, name: 'HOL', distM: Math.SQRT2 });
    // Fără suprafețe: până la etichetă.
    expect(nearestFire(fireState({ 101: 'FIRE' }), new Map(), [8, 4])?.distM).toBe(3);
  });

  it('spune ce cameră a blocat drumul vechi (fără camera de start)', () => {
    expect(blockedOnOldRoute(routeFrom103ViaHol, fireState({ 101: 'FIRE', 103: 'FIRE' }), areas)).toEqual({
      level: 'FIRE',
      names: ['HOL'],
    });
    expect(blockedOnOldRoute(routeFrom103ViaHol, fireState({ 101: 'SMOKE' }), areas)).toEqual({
      level: 'SMOKE',
      names: ['HOL'],
    });
    expect(blockedOnOldRoute(routeFrom103ViaHol, fireState({ 102: 'FIRE' }), areas).names).toEqual([]);
  });

  it('detectează schimbarea rutei și a stării focului', () => {
    expect(routeChanged(routeFrom103ViaHol, { ...routeFrom103ViaHol })).toBe(false);
    expect(routeChanged(routeFrom103ViaHol, routeFrom103ToExit2)).toBe(true);
    expect(fireKey(fireState())).toBe('');
    expect(fireKey(fireState({ 101: 'HEAT' }))).toBe('101:HEAT');
    // Doar predicția sau pasul nu schimbă cheia (ruta nu se recalculează degeaba).
    expect(fireKey(fireState({ 101: 'HEAT' }, { step: 3 }, [102]))).toBe('101:HEAT');
  });
});

describe('fireGeo — dispecerat', () => {
  const neighbours = new Map([
    [101, [102, 103]],
    [102, [101]],
    [103, [101]],
  ]);

  it('reface starea camerelor la un pas din replay', () => {
    const events = [
      { id: 1, step: 0, room_id: 101, type: 'SMOKE' as const },
      { id: 2, step: 1, room_id: 101, type: 'HEAT' as const },
      { id: 3, step: 2, room_id: 101, type: 'FIRE' as const },
      { id: 4, step: 3, room_id: 102, type: 'SMOKE' as const },
    ];
    expect([...replayLevels(events, 0)]).toEqual([[101, 'SMOKE']]);
    expect([...replayLevels(events, 2)]).toEqual([[101, 'FIRE']]);
    expect([...replayLevels(events, 3)]).toEqual([
      [101, 'FIRE'],
      [102, 'SMOKE'],
    ]);
  });

  it('predicția și săgețile merg din camerele atinse spre vecinii neatinși', () => {
    const levels = new Map([
      [101, 'FIRE'],
      [102, 'SMOKE'],
    ]);
    expect([...predictedRooms(levels, neighbours)]).toEqual([103]);
    const pos = new Map<number, [number, number]>([
      [101, [5, 4]],
      [102, [2, 6]],
      [103, [8, 6]],
    ]);
    expect(spreadArrows(levels, neighbours, pos)).toEqual([{ from: [5, 4], to: [8, 6], fromId: 101, toId: 103 }]);
  });

  it('sortează cererile de ajutor după urgență, apoi după distanța până la foc', () => {
    const fire = fireState({ 101: 'FIRE', 102: 'SMOKE' });
    const person = (tag: string, room: number, pos: [number, number], reasons: HelpReason[], since: string) => ({
      session_tag: tag,
      room_id: room,
      floor_id: 10,
      pos,
      reasons,
      since,
    });
    const sorted = sortEmergencies(
      [
        person('mobil', 103, [8, 6], ['REDUCED_MOBILITY'], '2026-11-08T10:00:00Z'),
        person('blocat', 102, [2, 6], ['TRAPPED'], '2026-11-08T10:05:00Z'),
        person('departe', 103, [9.5, 7.5], [], '2026-11-08T10:01:00Z'),
        person('aproape', 103, [7.2, 5.2], [], '2026-11-08T10:02:00Z'),
      ],
      fire,
      areas,
    );
    // Fum în cameră + „blocat” e primul; la urgență egală, cel mai aproape de foc.
    expect(sorted.map((p) => p.session_tag)).toEqual(['blocat', 'mobil', 'aproape', 'departe']);
    expect(sorted[0].urgency).toBeGreaterThan(sorted[1].urgency);
    expect(sorted[2].fireDistM!).toBeLessThan(sorted[3].fireDistM!);
  });
});
