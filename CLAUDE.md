# FireEvac — demo
Aplicație web pentru evacuare în caz de incendiu.
- Ocupant: alege clădirea pe hartă, etajul și camera; vede ruta cea mai scurtă și sigură spre ieșire și distanța până la foc.
- Pompier: vede în timp real extinderea focului (din detectoare, sprinklere și rapoartele ocupanților) și cea mai sigură rută de intrare spre camerele cu oameni.
- Admin: importă planuri DXF, marchează ieșiri, înregistrează incidente și cauzele lor.

## Structură
- backend/ = Spring Boot 3, Java 21, Maven, WebSocket STOMP. DB: PostgreSQL 16 din docker-compose.yml (port din `FIREEVAC_DB_PORT`, implicit 5434 — 5432/5433 sunt ocupate de PostgreSQL 17/18 instalate local), schema prin Flyway (`src/main/resources/db/migration`). H2 (mod PostgreSQL) doar în teste, profilul `test`. Pachete pe funcționalitate: `building`, `floor` (+ `floor.element`), `seed`.
- frontend/ = React + Vite + TypeScript, react-three-fiber, Leaflet.
- tools/ = scripturi Python (ezdxf) pentru import CAD.
- planuri/ = DWG originale; plans/ = DXF convertite. Ambele sunt în .gitignore — nu le comite niciodată (nici *.dwg, *.dxf, installere ODA *.exe/*.msi, target/).

## Reguli
- Unități în metri. Coordonatele planului se normalizează la (0,0) în colțul stânga-jos.
- Incendiul și senzorii (detectoare, sprinklere) sunt SIMULAȚI în demo; nu inventa date reale, statistici sau certificări.
- Fiecare funcționalitate nouă vine cu cel puțin un test.
- După fiecare pas, spune-mi exact cum îl verific (comandă + ce ar trebui să văd).

## Mediu: Windows
Comenzile trebuie să meargă pe Windows (PowerShell/cmd):
- backend (din backend/): `.\mvnw.cmd spring-boot:run`, teste `.\mvnw.cmd test`
- frontend (din frontend/): `npm install` o dată, apoi `npm run dev` (http://localhost:5173), teste `npm test`
- DB: `docker compose up -d`

## Note despre repo
- ezdxf nu citește DWG direct: fișierele din planuri/ se convertesc în DXF (ex. ODA File Converter) și se pun în plans/.
- main.c, src/ și out/ din rădăcină sunt resturi din exercițiile anterioare, nu fac parte din FireEvac.
