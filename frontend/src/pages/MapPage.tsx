import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import L from 'leaflet';
import { CircleMarker, MapContainer, Marker, TileLayer } from 'react-leaflet';
import { errorMessage, fetchBuildings, type Building } from '../api';
import { getCurrentPosition } from '../geo';

/** București — doar până se încarcă clădirile. */
const DEFAULT_CENTER: [number, number] = [44.4268, 26.1025];

const buildingIcon = L.divIcon({
  className: 'building-marker',
  html: '<span class="building-marker__pin" aria-hidden="true"></span>',
  iconSize: [36, 36],
  iconAnchor: [18, 34],
});

export default function MapPage() {
  const navigate = useNavigate();
  const [buildings, setBuildings] = useState<Building[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [map, setMap] = useState<L.Map | null>(null);
  const [me, setMe] = useState<[number, number] | null>(null);
  const [locating, setLocating] = useState(false);
  const [locateError, setLocateError] = useState<string | null>(null);

  useEffect(() => {
    const ctrl = new AbortController();
    fetchBuildings(ctrl.signal)
      .then(setBuildings)
      .catch((e) => {
        if (e.name !== 'AbortError') setLoadError(errorMessage(e));
      });
    return () => ctrl.abort();
  }, []);

  // Leaflet își măsoară containerul o singură dată; pe telefon acesta își schimbă mărimea
  // (bara de adrese, rotire), așa că îi spunem hărții să se re-măsoare.
  useEffect(() => {
    if (!map || typeof ResizeObserver === 'undefined') return;
    const ro = new ResizeObserver(() => map.invalidateSize());
    ro.observe(map.getContainer());
    return () => ro.disconnect();
  }, [map]);

  // Încadrează toate clădirile când harta și datele sunt gata.
  useEffect(() => {
    if (!map || !buildings || buildings.length === 0) return;
    map.invalidateSize();
    if (buildings.length === 1) {
      map.setView([buildings[0].latitude, buildings[0].longitude], 16);
    } else {
      map.fitBounds(
        L.latLngBounds(buildings.map((b) => [b.latitude, b.longitude] as [number, number])),
        { padding: [48, 48], maxZoom: 16 },
      );
    }
  }, [map, buildings]);

  async function locate() {
    setLocating(true);
    setLocateError(null);
    try {
      const pos = await getCurrentPosition();
      setMe(pos);
      map?.flyTo(pos, 16);
    } catch (e) {
      setLocateError(errorMessage(e));
    } finally {
      setLocating(false);
    }
  }

  const markers = useMemo(
    () =>
      (buildings ?? []).map((b) => (
        <Marker
          key={b.id}
          position={[b.latitude, b.longitude]}
          icon={buildingIcon}
          title={b.name}
          alt={b.name}
          keyboard
          eventHandlers={{ click: () => navigate(`/buildings/${b.id}`) }}
        />
      )),
    [buildings, navigate],
  );

  return (
    <div className="map-layout">
      <header className="topbar">
        <span className="brand">
          <span className="brand__mark" aria-hidden="true" />
          FireEvac
        </span>
        <span className="topbar__hint">Alege clădirea în care te afli</span>
      </header>

      <section className="map-wrap" aria-label="Harta clădirilor">
        <MapContainer
          ref={setMap}
          center={DEFAULT_CENTER}
          zoom={13}
          className="map"
          zoomControl={false}
          attributionControl
        >
          <TileLayer
            attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
            url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
            className="osm-tiles"
          />
          {markers}
          {me && (
            <CircleMarker
              center={me}
              radius={9}
              pathOptions={{ color: '#ffffff', weight: 3, fillColor: '#4da3ff', fillOpacity: 1 }}
            />
          )}
        </MapContainer>

        <div className="map-actions">
          <button type="button" className="btn btn--primary" onClick={locate} disabled={locating}>
            <span className="icon-locate" aria-hidden="true" />
            {locating ? 'Caut locația…' : 'Folosește locația mea'}
          </button>
          {locateError && (
            <p className="notice" role="alert">
              {locateError}
            </p>
          )}
        </div>
      </section>

      <aside className="building-list" aria-label="Clădiri">
        <h2>Clădiri</h2>
        {loadError && (
          <p className="notice" role="alert">
            Nu am putut încărca clădirile: {loadError}
          </p>
        )}
        {!buildings && !loadError && <p className="muted">Se încarcă…</p>}
        {buildings && buildings.length === 0 && <p className="muted">Nu există clădiri în baza de date.</p>}
        <ul>
          {buildings?.map((b) => (
            <li key={b.id}>
              <Link className="building-link" to={`/buildings/${b.id}`}>
                <span className="building-link__name">{b.name}</span>
                <span className="muted">
                  {b.floors.length} {b.floors.length === 1 ? 'etaj' : 'etaje'}
                </span>
              </Link>
            </li>
          ))}
        </ul>
      </aside>
    </div>
  );
}
