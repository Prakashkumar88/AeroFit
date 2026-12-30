import React, { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router';
import { extractApiErrorMessage, getActivities } from '../services/api';
import {
  computeBurnRate,
  formatActivityType,
  getActivityColor,
} from '../utils/activityMeta.js';
import ActivityIcon from './ActivityIcon.jsx';

const sortActivities = (list = [], sortBy = 'newest') => {
  const copy = [...list];
  if (sortBy === 'calories') {
    return copy.sort((a, b) => (Number(b.caloriesBurned) || 0) - (Number(a.caloriesBurned) || 0));
  }
  if (sortBy === 'duration') {
    return copy.sort((a, b) => (Number(b.duration) || 0) - (Number(a.duration) || 0));
  }
  return copy.sort(
    (a, b) => new Date(b.createdAt || b.startTime || 0) - new Date(a.createdAt || a.startTime || 0)
  );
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
    minute: '2-digit',
  });
};

const ActivityList = ({
  activities: propActivities,
  loading: propLoading,
  error: propError,
  onRetry,
  selectedType: controlledType,
  onSelectType,
}) => {
  const [standaloneActivities, setStandaloneActivities] = useState([]);
  const [standaloneLoading, setStandaloneLoading] = useState(true);
  const [standaloneError, setStandaloneError] = useState('');
  const [localTypeFilter, setLocalTypeFilter] = useState('ALL');
  const [sortBy, setSortBy] = useState('newest');
  const navigate = useNavigate();

  const isControlled = propActivities !== undefined;
  const activeType = controlledType !== undefined ? controlledType : localTypeFilter;
  const setActiveType = onSelectType || setLocalTypeFilter;

  const fetchStandaloneActivities = useCallback(async () => {
    setStandaloneLoading(true);
    setStandaloneError('');
    try {
      const response = await getActivities();
      setStandaloneActivities(sortActivities(response.data || [], 'newest'));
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
  const loading = propLoading !== undefined ? propLoading : isControlled ? false : standaloneLoading;
  const errorMessage = propError !== undefined ? propError : standaloneError;
  const handleRetry = onRetry || fetchStandaloneActivities;

  if (loading) {
    return (
      <div
        role="status"
        aria-live="polite"
        className="glass-panel"
        style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', minHeight: '220px', gap: '1rem' }}
      >
        <div className="spinner-lg" aria-hidden="true" />
        <span style={{ color: 'var(--text-secondary)', fontSize: '0.9rem' }}>Fetching workouts...</span>
      </div>
    );
  }

  if (errorMessage) {
    return (
      <div className="glass-panel animate-fade" role="alert" style={{ padding: '2rem', textAlign: 'center', display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '1rem' }}>
        <div className="alert-banner error">{errorMessage}</div>
        <button type="button" className="btn-secondary" onClick={handleRetry}>
          Retry Loading Workouts
        </button>
      </div>
    );
  }

  if (activities.length === 0) {
    return (
      <div className="glass-panel animate-fade" style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', padding: '3rem 2rem', textAlign: 'center', gap: '1rem' }}>
        <div className="stat-icon-badge" style={{ width: '58px', height: '58px', borderRadius: '50%' }}>
          <svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M18.36 6.64a9 9 0 1 1-12.73 0" />
            <line x1="12" y1="2" x2="12" y2="12" />
          </svg>
        </div>
        <div>
          <h4 style={{ fontSize: '1.1rem', fontWeight: 700, marginBottom: '0.3rem' }}>No Workouts Logged</h4>
          <p style={{ fontSize: '0.88rem', color: 'var(--text-muted)', maxWidth: '380px' }}>
            Log your first session on the left to unlock workout trends and personalized Gemini AI coaching insights.
          </p>
        </div>
      </div>
    );
  }

  const availableTypes = Array.from(new Set(activities.map((a) => a.type).filter(Boolean)));
  const filteredActivities = sortActivities(
    activeType === 'ALL' ? activities : activities.filter((a) => a.type === activeType),
    sortBy
  );

  return (
    <div>
      <div className="history-toolbar">
        <div className="filter-pill-row" role="group" aria-label="Filter workouts by type">
          <button
            type="button"
            className={`filter-pill ${activeType === 'ALL' ? 'active' : ''}`}
            onClick={() => setActiveType('ALL')}
          >
            All ({activities.length})
          </button>
          {availableTypes.map((t) => (
            <button
              key={t}
              type="button"
              className={`filter-pill ${activeType === t ? 'active' : ''}`}
              onClick={() => setActiveType(activeType === t ? 'ALL' : t)}
            >
              {formatActivityType(t)}
            </button>
          ))}
        </div>

        <select
          aria-label="Sort workouts"
          className="form-select"
          style={{ width: 'auto', minWidth: '165px', padding: '0.45rem 2.2rem 0.45rem 0.8rem', fontSize: '0.82rem' }}
          value={sortBy}
          onChange={(e) => setSortBy(e.target.value)}
        >
          <option value="newest">Sort: Newest First</option>
          <option value="calories">Sort: Highest Burn</option>
          <option value="duration">Sort: Longest Duration</option>
        </select>
      </div>

      <div className="activity-grid stagger-container">
        {filteredActivities.map((activity) => {
          const title = formatActivityType(activity.type);
          const burnRate = computeBurnRate(activity);
          const accent = getActivityColor(activity.type);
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
                  <div className="activity-icon-wrap" style={{ color: accent }}>
                    <ActivityIcon type={activity.type} size={20} />
                  </div>
                  <div>
                    <h4 style={{ fontSize: '1.02rem', fontWeight: 700 }}>{title}</h4>
                    <span style={{ fontSize: '0.74rem', color: 'var(--text-muted)' }}>
                      {formatDate(activity.createdAt || activity.startTime)}
                    </span>
                  </div>
                </div>

                <span style={{ color: 'var(--text-muted)' }} aria-hidden="true">
                  <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round">
                    <polyline points="9 18 15 12 9 6" />
                  </svg>
                </span>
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
                <div className="activity-meta-item">
                  <span className="activity-meta-label">Intensity</span>
                  <span className="activity-meta-value">
                    {burnRate ? `${burnRate}/m` : '—'}
                  </span>
                </div>
              </div>

              {activity.additionalMetrics && Object.keys(activity.additionalMetrics).length > 0 && (
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.4rem', borderTop: '1px solid var(--panel-border)', paddingTop: '0.65rem' }}>
                  {Object.entries(activity.additionalMetrics).map(([key, val]) => {
                    if (val === '' || val === null || val === undefined) return null;
                    const formattedKey = key.replace(/([A-Z])/g, ' $1').replace(/^./, (str) => str.toUpperCase());
                    return (
                      <span
                        key={key}
                        style={{
                          fontSize: '0.73rem',
                          background: 'var(--surface-subtle)',
                          padding: '0.2rem 0.52rem',
                          borderRadius: '6px',
                          border: '1px solid var(--panel-border)',
                          color: 'var(--text-secondary)',
                        }}
                      >
                        <strong>{formattedKey}:</strong> {String(val)}
                      </span>
                    );
                  })}
                </div>
              )}

              <div className="activity-card-footer">
                <span>AI Coach Insights</span>
                <span style={{ color: 'var(--primary-color)', fontWeight: 700 }}>Inspect →</span>
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
};

export default ActivityList;
