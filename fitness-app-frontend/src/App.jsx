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

  return (
    <div className="main-content animate-fade">
      <div style={{ display: 'flex', flexDirection: 'column', gap: '0.25rem', marginBottom: '0.5rem' }}>
        <h1 style={{ fontSize: '2rem', fontWeight: 800 }}>
          {getGreeting()}, <span style={{ color: 'var(--primary-color)' }}>{getUserName()}</span>!
        </h1>
        <p style={{ color: 'var(--text-secondary)', fontSize: '0.95rem' }}>
          Here is your fitness dashboard. Track your daily activities and view AI insights.
        </p>
      </div>

      <div className="dashboard-grid">
        <div>
          <ActivityForm onActivityAdded={onActivityAdded} />
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: '2rem' }}>
          <DashboardStats activities={activities} />

          <div>
            <h3 style={{ fontSize: '1.25rem', fontWeight: 800, marginBottom: '1.25rem', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
                <line x1="9" y1="18" x2="15" y2="18"></line>
                <line x1="10" y1="14" x2="14" y2="14"></line>
                <path d="M12 2L2 7l10 5 10-5-10-5z"></path>
                <path d="M2 17l10 5 10-5"></path>
                <path d="M2 12l10 5 10-5"></path>
              </svg>
              Workout History
            </h3>
            <ActivityList
              activities={activities}
              loading={loading}
              error={error}
              onRetry={onRetry}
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
      <div className="login-backdrop">
        <div className="login-card glass-panel animate-fade">
          <div style={{ display: 'inline-flex', padding: '0.85rem', borderRadius: '16px', background: 'rgba(16, 185, 129, 0.1)', color: 'var(--primary-color)', marginBottom: '0.5rem' }}>
            <svg width="36" height="36" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
              <path d="M22 12h-4l-3 9L9 3l-3 9H2" />
            </svg>
          </div>

          <h1 style={{ fontSize: '2.25rem', fontWeight: 800, letterSpacing: '-0.02em' }}>AeroFit</h1>
          <p style={{ color: 'var(--text-secondary)', fontSize: '0.95rem', lineHeight: '1.5' }}>
            Your intelligent workout tracker &amp; Gemini AI fitness coach. Track metrics, calories burned, and receive actionable recovery advice.
          </p>

          {sessionExpired && (
            <div className="alert-banner warning" role="alert">
              <span>Your session expired or was rejected by the server. Please sign in again.</span>
            </div>
          )}

          {authError && (
            <div className="alert-banner error" role="alert">
              <span>Authentication error: {String(authError)}</span>
            </div>
          )}

          <button
            type="button"
            className="btn-primary"
            style={{ width: '100%', fontSize: '1rem', padding: '0.9rem 1.5rem', marginTop: '0.5rem' }}
            onClick={() => logIn()}
          >
            Login / Sign Up with Keycloak
          </button>

          <p style={{ fontSize: '0.75rem', color: 'var(--text-muted)', marginTop: '0.5rem' }}>
            Secured by OAuth 2.0 + OIDC PKCE Identity Provider
          </p>
        </div>
      </div>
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
