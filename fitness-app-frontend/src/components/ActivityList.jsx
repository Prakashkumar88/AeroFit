import React, { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router';
import { extractApiErrorMessage, getActivities } from '../services/api';

const sortNewestFirst = (list = []) =>
  [...list].sort((a, b) => new Date(b.createdAt || b.startTime || 0) - new Date(a.createdAt || a.startTime || 0));

const ActivityList = ({ activities: propActivities, loading: propLoading, error: propError, onRetry }) => {
  const [standaloneActivities, setStandaloneActivities] = useState([]);
  const [standaloneLoading, setStandaloneLoading] = useState(true);
  const [standaloneError, setStandaloneError] = useState('');
  const navigate = useNavigate();

  const isControlled = propActivities !== undefined;

  const fetchStandaloneActivities = useCallback(async () => {
    setStandaloneLoading(true);
    setStandaloneError('');
    try {
      const response = await getActivities();
      setStandaloneActivities(sortNewestFirst(response.data || []));
    } catch (error) {
      setStandaloneError(extractApiErrorMessage(error, 'Failed to load workout history.'));
    } finally {
      setStandaloneLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!isControlled) {
      fetchStandaloneActivities();
    }
  }, [isControlled, fetchStandaloneActivities]);

  const activities = isControlled ? propActivities : standaloneActivities;
  const loading = propLoading !== undefined ? propLoading : (isControlled ? false : standaloneLoading);
  const errorMessage = propError !== undefined ? propError : standaloneError;
  const handleRetry = onRetry || fetchStandaloneActivities;

  const getActivityIcon = (type) => {
    const strokeWidth = 2;
    const color = 'currentColor';

    switch (type) {
      case 'RUNNING':
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M4 16v-2a2 2 0 1 1 4 0v2"></path>
            <path d="M12 14v2"></path>
            <path d="M16 12v4"></path>
            <path d="M13 6.5a2.5 2.5 0 0 1 5 0V8"></path>
            <path d="M2 22h20"></path>
          </svg>
        );
      case 'WALKING':
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M13 4a1 1 0 1 0-2 0 1 1 0 0 0 2 0zM6 15l2.5-3.5L12 15l3.5-3.5L18 15"></path>
            <path d="M3 22h18"></path>
          </svg>
        );
      case 'CYCLING':
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <circle cx="5.5" cy="17.5" r="3.5"></circle>
            <circle cx="18.5" cy="17.5" r="3.5"></circle>
            <path d="M15 6a2 2 0 1 0 0-4 2 2 0 0 0 0 4zm-3 11.5V14l-3-3 4-3 2 3h4"></path>
          </svg>
        );
      case 'SWIMMING':
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M2 6c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1"></path>
            <path d="M2 12c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1"></path>
            <path d="M2 18c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1c.6.5 1.2 1 2.5 1s1.9-.5 2.5-1"></path>
          </svg>
        );
      case 'WEIGHT_TRAINING':
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M6 4h12M6 20h12M12 4v16M3 8h6M3 16h6M15 8h6M15 16h6"></path>
          </svg>
        );
      case 'YOGA':
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <circle cx="12" cy="5" r="2"></circle>
            <path d="M12 7c-2 0-4.5 1-4.5 3 0 2 1.5 3 4.5 3s4.5-1 4.5-3c0-2-2.5-3-4.5-3zM5 17c0-2.5 3-4 7-4s7 1.5 7 4-3 3-7 3-7-.5-7-3z"></path>
          </svg>
        );
      case 'HIIT':
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"></polygon>
          </svg>
        );
      case 'CARDIO':
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M22 12h-4l-3 9L9 3l-3 9H2"></path>
          </svg>
        );
      case 'STRETCHING':
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <circle cx="18" cy="6" r="2"></circle>
            <path d="M4 22V15c0-1.5 1-2.5 2.5-2.5H12l3-4V6"></path>
            <path d="M11 12.5V17l-3 4"></path>
          </svg>
        );
      default:
        return (
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke={color} strokeWidth={strokeWidth} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <circle cx="12" cy="12" r="10"></circle>
            <path d="M8 12h8M12 8v8"></path>
          </svg>
        );
    }
  };

  const formatType = (type) => {
    if (!type) return 'Workout';
    return String(type).replace(/_/g, ' ').toLowerCase().replace(/\b\w/g, c => c.toUpperCase());
  };

  const formatDate = (dateStr) => {
    if (!dateStr) return 'Recently';
    const date = new Date(dateStr);
    if (Number.isNaN(date.getTime())) return 'Recently';
    const now = new Date();

    if (date.toDateString() === now.toDateString()) {
      return `Today, ${date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`;
    }

    const yesterday = new Date();
    yesterday.setDate(now.getDate() - 1);
    if (date.toDateString() === yesterday.toDateString()) {
      return `Yesterday, ${date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`;
    }

    return date.toLocaleDateString(undefined, {
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit'
    });
  };

  if (loading) {
    return (
      <div role="status" aria-live="polite" style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', minHeight: '200px', gap: '1rem' }}>
        <div className="spinner-lg" aria-hidden="true" />
        <span style={{ color: 'var(--text-secondary)', fontSize: '0.9rem' }}>Fetching workouts...</span>
      </div>
    );
  }

  if (errorMessage) {
    return (
      <div className="glass-panel animate-fade" role="alert" style={{ padding: '2rem', textAlign: 'center', display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '1rem' }}>
        <div className="alert-banner error" style={{ width: '100%' }}>
          {errorMessage}
        </div>
        <button type="button" className="btn-secondary" onClick={handleRetry}>
          Retry Loading Workouts
        </button>
      </div>
    );
  }

  if (activities.length === 0) {
    return (
      <div className="glass-panel animate-fade" style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', padding: '3rem 2rem', textAlign: 'center', gap: '1rem' }}>
        <div style={{ background: 'var(--panel-border)', color: 'var(--text-secondary)', width: '60px', height: '60px', borderRadius: '50%', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
          <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M18.36 6.64a9 9 0 1 1-12.73 0"></path>
            <line x1="12" y1="2" x2="12" y2="12"></line>
          </svg>
        </div>
        <div>
          <h4 style={{ fontSize: '1.1rem', fontWeight: 600, marginBottom: '0.25rem' }}>No Workouts Logged</h4>
          <p style={{ fontSize: '0.85rem', color: 'var(--text-muted)' }}>Start logging your workouts to get personalized AI coaching feedback!</p>
        </div>
      </div>
    );
  }

  return (
    <div className="activity-grid stagger-container">
      {activities.map((activity) => {
        const title = formatType(activity.type);
        const openDetail = () => navigate(`/activities/${activity.id}`);

        return (
          <div
            key={activity.id}
            role="button"
            tabIndex={0}
            aria-label={`View ${title} workout (${activity.duration} minutes, ${activity.caloriesBurned} kcal)`}
            className="activity-card glass-panel"
            onClick={openDetail}
            onKeyDown={(e) => {
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                openDetail();
              }
            }}
          >
            <div className="activity-card-header">
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
                <div className="activity-icon-wrap">
                  {getActivityIcon(activity.type)}
                </div>
                <div>
                  <h4 style={{ fontSize: '1rem', fontWeight: 700 }}>
                    {title}
                  </h4>
                  <span style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>
                    {formatDate(activity.createdAt || activity.startTime)}
                  </span>
                </div>
              </div>

              <div style={{ color: 'var(--text-muted)' }} aria-hidden="true">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
                  <polyline points="9 18 15 12 9 6"></polyline>
                </svg>
              </div>
            </div>

            <div className="activity-meta">
              <div className="activity-meta-item">
                <span className="activity-meta-label">Duration</span>
                <span className="activity-meta-value">{activity.duration} min</span>
              </div>
              <div className="activity-meta-item">
                <span className="activity-meta-label">Burned</span>
                <span className="activity-meta-value" style={{ color: 'var(--primary-color)' }}>
                  {activity.caloriesBurned} kcal
                </span>
              </div>
            </div>

            {activity.additionalMetrics && Object.keys(activity.additionalMetrics).length > 0 && (
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.5rem', borderTop: '1px solid var(--panel-border)', paddingTop: '0.75rem' }}>
                {Object.entries(activity.additionalMetrics).map(([key, val]) => {
                  if (val === '' || val === null || val === undefined) return null;
                  const formattedKey = key.replace(/([A-Z])/g, ' $1').replace(/^./, str => str.toUpperCase());
                  return (
                    <span
                      key={key}
                      style={{
                        fontSize: '0.75rem',
                        background: 'rgba(255,255,255,0.03)',
                        padding: '0.2rem 0.5rem',
                        borderRadius: '6px',
                        border: '1px solid var(--panel-border)',
                        color: 'var(--text-secondary)'
                      }}
                    >
                      <strong>{formattedKey}:</strong> {String(val)}
                    </span>
                  );
                })}
              </div>
            )}
          </div>
        );
      })}
    </div>
  );
};

export default ActivityList;
