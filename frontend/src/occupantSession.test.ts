import { occupantId } from './occupantSession';

describe('occupantId', () => {
  beforeEach(() => sessionStorage.clear());

  it('e un UUID aleator, același pe tot tab-ul', () => {
    const a = occupantId();
    expect(a).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    expect(occupantId()).toBe(a);
  });

  it('o sesiune nouă primește alt id', () => {
    const a = occupantId();
    sessionStorage.clear();
    expect(occupantId()).not.toBe(a);
  });
});
