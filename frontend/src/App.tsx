import { Link, Route, Routes, useLocation } from 'react-router-dom';
import MapPage from './pages/MapPage';
import BuildingPage from './pages/BuildingPage';
import StartPage from './pages/StartPage';
import DispatchPage from './pages/DispatchPage';
import { RequireRole, RoleBadge } from './components/RoleBadge';

export default function App() {
  const onStart = useLocation().pathname === '/';
  return (
    <>
      {!onStart && <RoleBadge />}
      <Routes>
        <Route path="/" element={<StartPage />} />
        <Route
          path="/harta"
          element={
            <RequireRole>
              <MapPage />
            </RequireRole>
          }
        />
        <Route
          path="/buildings/:id"
          element={
            <RequireRole>
              <BuildingPage />
            </RequireRole>
          }
        />
        <Route
          path="/dispecerat"
          element={
            <RequireRole roles={['FIREFIGHTER', 'ADMIN']}>
              <DispatchPage />
            </RequireRole>
          }
        />
        <Route
          path="*"
          element={
            <main className="page">
              <h1>Pagina nu există</h1>
              <Link className="btn" to="/">
                Înapoi la început
              </Link>
            </main>
          }
        />
      </Routes>
    </>
  );
}
