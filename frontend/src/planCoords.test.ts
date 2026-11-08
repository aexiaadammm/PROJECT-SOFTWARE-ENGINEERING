import { clientToPlan, nearest } from './planCoords';

describe('clientToPlan', () => {
  // Plan 10 × 8 m cu margine de 1 m → viewBox (-1, -1, 12, 10).
  const vb = { x: -1, y: -1, width: 12, height: 10 };

  it('transformă click-ul în metri, cu y în sus', () => {
    const rect = { left: 0, top: 0, width: 120, height: 100 }; // 10 px / m
    expect(clientToPlan(rect, vb, 8, 10, 90)).toEqual([0, 0]); // colțul stânga-jos al planului
    expect(clientToPlan(rect, vb, 8, 40, 50)).toEqual([3, 4]);
  });

  it('ține cont de centrare (preserveAspectRatio meet) și de poziția SVG-ului în pagină', () => {
    // 200 × 100 px: scara e dată de înălțime (10 px / m), planul e centrat cu 40 px gol în stânga.
    const rect = { left: 15, top: 20, width: 200, height: 100 };
    const [x, y] = clientToPlan(rect, vb, 8, 15 + 40 + 10 * 1, 20 + 10 * 3);
    expect(x).toBeCloseTo(0);
    expect(y).toBeCloseTo(6);
  });
});

describe('nearest', () => {
  const rooms = [
    { id: 1, pos: [0, 0] as [number, number] },
    { id: 2, pos: [5, 0] as [number, number] },
  ];

  it('alege cea mai apropiată cameră din rază', () => {
    expect(nearest(rooms, [4, 1], 1.5)?.id).toBe(2);
  });

  it('nu alege nimic dacă toate sunt prea departe', () => {
    expect(nearest(rooms, [2.5, 3], 1.5)).toBeNull();
  });
});
