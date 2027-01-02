import { lazy, Suspense, useEffect } from "react";
import { Routes, Route } from "react-router-dom";
import { ProtectedRoute } from "./lib/auth-guard";
import { I18nProvider } from "./lib/i18n";
import { loadSettings } from "./lib/settings";

const Login = lazy(() => import("./pages/Login"));
const Home = lazy(() => import("./pages/Home"));
const Search = lazy(() => import("./pages/Search"));
const Work = lazy(() => import("./pages/Work"));
const Meta = lazy(() => import("./pages/Meta"));
const Read = lazy(() => import("./pages/Read"));
const Library = lazy(() => import("./pages/Library"));
const History = lazy(() => import("./pages/History"));
const Settings = lazy(() => import("./pages/Settings"));

export default function App() {
  useEffect(() => {
    void loadSettings();
  }, []);

  return (
    <I18nProvider>
      <Suspense fallback={null}>
      <Routes>
        <Route path="/" element={<Home />} />
        <Route path="/login" element={<Login />} />
        <Route element={<ProtectedRoute />}>
          <Route path="/search" element={<Search />} />
          <Route path="/work/:sourceId/:workId" element={<Work />} />
          <Route path="/meta/:anilistId" element={<Meta />} />
          <Route path="/read/:sourceId/:chapterId" element={<Read />} />
          <Route path="/library" element={<Library />} />
          <Route path="/history" element={<History />} />
          <Route path="/settings" element={<Settings />} />
        </Route>
      </Routes>
      </Suspense>
    </I18nProvider>
  );
}
