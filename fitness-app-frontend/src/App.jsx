import React, { useCallback, useContext, useEffect, useRef, useState } from "react";
import { AuthContext } from "react-oauth2-code-pkce";
import { useDispatch, useSelector } from "react-redux";
import {
  BrowserRouter as Router,
  Navigate,
  Route,
  Routes,
} from "react-router";
import { logout, setCredentials } from "./store/authSlice";
import { extractApiErrorMessage, getActivities } from "./services/api";
import ActivityForm from "./components/ActivityForm";
import ActivityList from "./components/ActivityList";
import ActivityDetail from "./components/ActivityDetail";
import ProfilePage from "./components/ProfilePage";
import Navbar from "./components/Navbar";
import SettingsPanel from "./components/SettingsPanel";
import DashboardStats from "./components/DashboardStats";
import WorkoutAnalytics from "./components/WorkoutAnalytics";
import LandingPage from "./components/LandingPage";

const ProtectedRoute = ({ isAuthenticated, children }) => {
  if (!isAuthenticated) {
    return <Navigate to="/" replace />;
  }
  return children;
};

const DashboardPage = ({
  activities,
  loading,
  error,
  onRetry,
  onActivityAdded,
  user,
}) => {
  const [selectedType, setSelectedType] = useState("ALL");

  const getGreeting = () => {
    const hr = new Date().getHours();
    if (hr < 12) return "Good morning";
    if (hr < 17) return "Good afternoon";
    return "Good evening";
  };

  const getUserName = () => {
    if (!user) return "Athlete";
    if (user.given_name) return user.given_name;
    if (user.name) return user.name.split(" ")[0];
    if (user.email) return user.email.split("@")[0];
    return "Athlete";
  };

  const todayLabel = new Date().toLocaleDateString(undefined, {
    weekday: "long",
    month: "short",
    day: "numeric",
  });

  return (
    <div className="main-content animate-fade">
      <section className="hero-greeting-bar glass-panel" aria-label="Athlete welcome overview">
        <div style={{ position: "relative", zIndex: 1 }}>
          <span className="hero-kicker">
            <span>{todayLabel}</span>
            <span>·</span>
            <span>Training Hub</span>
          </span>
          <h1 className="hero-title">
            {getGreeting()}, <span style={{ color: "var(--primary-color)" }}>{getUserName()}</span>
          </h1>
          <p style={{ color: "var(--text-secondary)", fontSize: "0.94rem", marginTop: "0.3rem" }}>
            Log sessions, monitor output velocity, and inspect asynchronous Gemini coaching feedback.
          </p>
        </div>

        <button
          type="button"
          className="btn-secondary"
          onClick={onRetry}
          disabled={loading}
          style={{ position: "relative", zIndex: 1, padding: "0.55rem 1rem", fontSize: "0.84rem" }}
        >
          <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <polyline points="23 4 23 10 17 10" />
            <path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10" />
          </svg>
          <span>{loading ? "Syncing..." : "Refresh History"}</span>
        </button>
      </section>

      <div className="dashboard-grid">
        <div className="dashboard-sidebar">
          <ActivityForm onActivityAdded={onActivityAdded} />
        </div>

        <div className="dashboard-main-col">
          <DashboardStats activities={activities} />

          <WorkoutAnalytics
            activities={activities}
            selectedType={selectedType}
            onSelectType={setSelectedType}
          />

          <div>
            <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", marginBottom: "0.85rem", flexWrap: "wrap", gap: "0.5rem" }}>
              <h3 style={{ fontSize: "1.15rem", fontWeight: 800, display: "flex", alignItems: "center", gap: "0.5rem" }}>
                <svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="var(--primary-color)" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                  <path d="M12 2L2 7l10 5 10-5-10-5z" />
                  <path d="M2 17l10 5 10-5" />
                  <path d="M2 12l10 5 10-5" />
                </svg>
                Workout History
              </h3>
              <span style={{ fontSize: "0.78rem", color: "var(--text-muted)" }}>
                Click any session card to inspect AI insights
              </span>
            </div>

            <ActivityList
              activities={activities}
              loading={loading}
              error={error}
              onRetry={onRetry}
              selectedType={selectedType}
              onSelectType={setSelectedType}
            />
          </div>
        </div>
      </div>
    </div>
  );
};

function App() {
  const { token, tokenData, logIn, logOut, error: authError } = useContext(AuthContext);
  const sessionExpired = useSelector((state) => state.auth.sessionExpired);
  const dispatch = useDispatch();
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [activities, setActivities] = useState([]);
  const [loadingActivities, setLoadingActivities] = useState(true);
  const [activitiesError, setActivitiesError] = useState("");
  const initializedSubRef = useRef(null);

  const fetchUserActivities = useCallback(async () => {
    setLoadingActivities(true);
    setActivitiesError("");
    try {
      const response = await getActivities();
      const sorted = [...(response.data || [])].sort((a, b) => {
        return new Date(b.createdAt || b.startTime) - new Date(a.createdAt || a.startTime);
      });
      setActivities(sorted);
    } catch (error) {
      setActivities([]);
      setActivitiesError(
        extractApiErrorMessage(error, "Could not load your workout history.")
      );
    } finally {
      setLoadingActivities(false);
    }
  }, []);

  useEffect(() => {
    if (token && tokenData) {
      dispatch(setCredentials({ token, user: tokenData }));
      if (initializedSubRef.current !== tokenData.sub) {
        initializedSubRef.current = tokenData.sub;
        fetchUserActivities();
      }
    } else {
      initializedSubRef.current = null;
      setActivities([]);
      setActivitiesError("");
    }
  }, [token, tokenData, dispatch, fetchUserActivities]);

  const handleLogout = () => {
    initializedSubRef.current = null;
    setActivities([]);
    setActivitiesError("");
    dispatch(logout());
    logOut();
  };

  if (!token) {
    return (
      <LandingPage
        onLogin={() => logIn()}
        sessionExpired={sessionExpired}
        authError={authError}
      />
    );
  }

  return (
    <Router>
      <div className="app-container">
        <Navbar
          userEmail={tokenData?.email}
          onOpenSettings={() => setSettingsOpen(true)}
          onLogout={handleLogout}
        />

        <SettingsPanel isOpen={settingsOpen} onClose={() => setSettingsOpen(false)} />

        <Routes>
          <Route
            path="/activities"
            element={
              <ProtectedRoute isAuthenticated={Boolean(token)}>
                <DashboardPage
                  activities={activities}
                  loading={loadingActivities}
                  error={activitiesError}
                  onRetry={fetchUserActivities}
                  onActivityAdded={fetchUserActivities}
                  user={tokenData}
                />
              </ProtectedRoute>
            }
          />
          <Route
            path="/activities/:id"
            element={
              <ProtectedRoute isAuthenticated={Boolean(token)}>
                <ActivityDetail />
              </ProtectedRoute>
            }
          />
          <Route
            path="/profile"
            element={
              <ProtectedRoute isAuthenticated={Boolean(token)}>
                <ProfilePage />
              </ProtectedRoute>
            }
          />
          <Route path="/" element={<Navigate to="/activities" replace />} />
          <Route path="*" element={<Navigate to="/activities" replace />} />
        </Routes>
      </div>
    </Router>
  );
}

export default App;
