import { Link, Route, Routes } from 'react-router-dom';
import MapPage from './pages/MapPage';
import BuildingPage from './pages/BuildingPage';

export default function App() {
  return (
    <Routes>
      <Route path="/" element={<MapPage />} />
      <Route path="/buildings/:id" element={<BuildingPage />} />
      <Route
        path="*"
        element={
          <main className="page">
            <h1>Pagina nu există</h1>
            <Link className="btn" to="/">
              Înapoi la hartă
            </Link>
          </main>
        }
      />
    </Routes>
  );
}
