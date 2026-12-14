/** Locația curentă a utilizatorului, cu mesaje de eroare pe înțelesul lui. */
export function getCurrentPosition(timeoutMs = 10000): Promise<[number, number]> {
  return new Promise((resolve, reject) => {
    if (!('geolocation' in navigator) || !navigator.geolocation) {
      reject(new Error('Browserul nu oferă localizare.'));
      return;
    }
    if (!window.isSecureContext) {
      // Pe telefon, prin http://<ip>:5173, browserul blochează localizarea (cere https sau localhost).
      reject(new Error('Localizarea merge doar pe https sau pe localhost.'));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (p) => resolve([p.coords.latitude, p.coords.longitude]),
      (err) => {
        const messages: Record<number, string> = {
          1: 'Nu ai permis accesul la locație. Activează-l din setările browserului.',
          2: 'Locația nu poate fi determinată acum.',
          3: 'Localizarea durează prea mult. Încearcă din nou.',
        };
        reject(new Error(messages[err.code] ?? 'Localizarea a eșuat.'));
      },
      { enableHighAccuracy: true, timeout: timeoutMs, maximumAge: 30000 },
    );
  });
}
