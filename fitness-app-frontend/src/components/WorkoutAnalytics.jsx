import React from 'react';
import { formatActivityType, getActivityColor } from '../utils/activityMeta.js';

const formatShortLabel = (activity) => {
  const date = new Date(activity.createdAt || activity.startTime || 0);
  if (Number.isNaN(date.getTime())) {
    return formatActivityType(activity.type).slice(0, 5);
  }
  return date.toLocaleDateString(undefined, { month: 'short', day: 'numeric' });
};

const WorkoutAnalytics = ({ activities = [], selectedType = 'ALL', onSelectType }) => {
  if (!activities || activities.length === 0) {
    return null;
  }

  const recentSessions = [...activities].slice(0, 7).reverse();
  const maxCalories = Math.max(
    ...recentSessions.map((item) => Number(item.caloriesBurned) || 0),
    1
  );

  const typeCounts = activities.reduce((acc, item) => {
    const key = item.type || 'OTHER';
    acc[key] = (acc[key] || 0) + 1;
    return acc;
  }, {});

  const breakdown = Object.entries(typeCounts)
    .map(([type, count]) => ({
      type,
      label: formatActivityType(type),
      count,
      percent: Math.round((count / activities.length) * 100),
      color: getActivityColor(type),
    }))
    .sort((a, b) => b.count - a.count);

  return (
    <section className="analytics-grid animate-fade" aria-label="Workout trends and modality breakdown">
      <div className="analytics-card glass-panel">
        <div className="analytics-header">
          <div>
            <h3 className="analytics-title">Recent Energy Output</h3>
            <span className="analytics-caption">
              Last {recentSessions.length} logged {recentSessions.length === 1 ? 'session' : 'sessions'} (kcal)
            </span>
          </div>
          <span className="status-badge completed">Live History</span>
        </div>

        <div className="trend-bars-row" role="list" aria-label="Calories burned by recent workout">
          {recentSessions.map((session, index) => {
            const calories = Number(session.caloriesBurned) || 0;
            const heightPct = Math.max(12, Math.round((calories / maxCalories) * 100));
            return (
              <div
                key={session.id || `trend-${index}`}
                className="trend-bar-col"
                role="listitem"
                title={`${formatActivityType(session.type)}: ${calories} kcal (${session.duration || 0} min)`}
              >
                <span style={{ fontSize: '0.68rem', fontWeight: 700, color: 'var(--text-secondary)' }}>
                  {calories}
                </span>
                <div className="trend-bar-track">
                  <div
                    className="trend-bar-fill"
                    style={{ height: `${heightPct}%` }}
                  />
                </div>
                <span className="trend-bar-label">{formatShortLabel(session)}</span>
              </div>
            );
          })}
        </div>
      </div>

      <div className="analytics-card glass-panel">
        <div className="analytics-header">
          <div>
            <h3 className="analytics-title">Training Mix</h3>
            <span className="analytics-caption">Click a discipline to filter history</span>
          </div>
          {selectedType !== 'ALL' && onSelectType && (
            <button
              type="button"
              className="preset-chip active"
              onClick={() => onSelectType('ALL')}
            >
              Show All
            </button>
          )}
        </div>

        <div className="modality-stack-bar" aria-hidden="true">
          {breakdown.map((item) => (
            <div
              key={item.type}
              style={{
                width: `${item.percent}%`,
                backgroundColor: item.color,
                minWidth: '6px',
              }}
            />
          ))}
        </div>

        <div className="modality-legend-list">
          {breakdown.slice(0, 4).map((item) => {
            const isSelected = selectedType === item.type;
            return (
              <button
                key={item.type}
                type="button"
                onClick={() => onSelectType && onSelectType(isSelected ? 'ALL' : item.type)}
                className="modality-legend-item"
                style={{
                  background: isSelected ? 'var(--primary-soft)' : 'transparent',
                  border: '1px solid',
                  borderColor: isSelected ? 'var(--primary-color)' : 'transparent',
                  borderRadius: '8px',
                  padding: '0.28rem 0.45rem',
                  cursor: onSelectType ? 'pointer' : 'default',
                  fontFamily: 'inherit',
                  textAlign: 'left',
                  width: '100%',
                }}
              >
                <span style={{ display: 'flex', alignItems: 'center' }}>
                  <span className="modality-dot" style={{ backgroundColor: item.color }} />
                  <span>{item.label}</span>
                </span>
                <span style={{ fontWeight: 700, color: 'var(--text-primary)' }}>
                  {item.count} ({item.percent}%)
                </span>
              </button>
            );
          })}
        </div>
      </div>
    </section>
  );
};

export default WorkoutAnalytics;
