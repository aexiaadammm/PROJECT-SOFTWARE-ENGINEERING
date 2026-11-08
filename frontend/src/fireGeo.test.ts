import {
  blockedOnOldRoute,
  distToRect,
  fireKey,
  indexAreas,
  nearestFire,
  roomAt,
  roomsAlong,
  routeChanged,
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
