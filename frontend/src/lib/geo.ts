/* The device's current GPS position (phone punch, club position). Needs HTTPS or localhost. */

export interface Fix {
  latitude: number;
  longitude: number;
  /** Metres. */
  accuracy: number;
}

/** Rejects with an i18n key: geo.denied | geo.unavailable | geo.unsupported. */
export function currentPosition(): Promise<Fix> {
  return new Promise((resolve, reject) => {
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      reject(new Error('geo.unsupported'));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (p) => resolve({ latitude: p.coords.latitude, longitude: p.coords.longitude, accuracy: p.coords.accuracy }),
      (e) => reject(new Error(e.code === e.PERMISSION_DENIED ? 'geo.denied' : 'geo.unavailable')),
      { enableHighAccuracy: true, timeout: 20_000, maximumAge: 0 },
    );
  });
}

/** Google Maps link for a position. */
export function mapLink(latitude: number, longitude: number): string {
  return `https://www.google.com/maps?q=${latitude},${longitude}`;
}
