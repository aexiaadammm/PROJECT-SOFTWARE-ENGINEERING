import { getCurrentPosition } from './geo';

function stubGeolocation(impl: (ok: PositionCallback, fail: PositionErrorCallback) => void) {
  vi.stubGlobal('navigator', { ...navigator, geolocation: { getCurrentPosition: vi.fn(impl) } });
  vi.stubGlobal('isSecureContext', true);
}

describe('getCurrentPosition', () => {
  it('întoarce [lat, lng]', async () => {
    stubGeolocation((ok) => ok({ coords: { latitude: 44.43, longitude: 26.1 } } as GeolocationPosition));
    await expect(getCurrentPosition()).resolves.toEqual([44.43, 26.1]);
  });

  it('explică refuzul permisiunii', async () => {
    stubGeolocation((_ok, fail) => fail({ code: 1 } as GeolocationPositionError));
    await expect(getCurrentPosition()).rejects.toThrow(/Nu ai permis accesul la locație/);
  });

  it('explică de ce nu merge pe http (ex. telefon prin IP)', async () => {
    stubGeolocation((ok) => ok({ coords: { latitude: 0, longitude: 0 } } as GeolocationPosition));
    vi.stubGlobal('isSecureContext', false);
    await expect(getCurrentPosition()).rejects.toThrow(/https/);
  });
});
