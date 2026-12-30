import React from 'react';

const DashboardStats = ({ activities = [] }) => {
  const totalWorkouts = activities.length;
  const totalDuration = activities.reduce((sum, act) => sum + (Number(act.duration) || 0), 0);
  const totalCalories = activities.reduce((sum, act) => sum + (Number(act.caloriesBurned) || 0), 0);
  const avgDuration = totalWorkouts > 0 ? Math.round(totalDuration / totalWorkouts) : 0;
  const avgBurnRate = totalDuration > 0 ? (totalCalories / totalDuration).toFixed(1) : '0.0';
  const distinctTypes = new Set(activities.map((act) => act.type).filter(Boolean)).size;

  const stats = [
    {
      label: 'Total Workouts',
      value: totalWorkouts,
      suffix: '',
      subtext: totalWorkouts > 0 ? `${distinctTypes} active ${distinctTypes === 1 ? 'discipline' : 'disciplines'}` : 'Ready for first session',
      icon: (
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <path d="M18 8h1a4 4 0 0 1 0 8h-1" />
          <path d="M2 8h16v9a4 4 0 0 1-4 4H6a4 4 0 0 1-4-4V8z" />
          <line x1="6" y1="1" x2="6" y2="4" />
          <line x1="10" y1="1" x2="10" y2="4" />
          <line x1="14" y1="1" x2="14" y2="4" />
        </svg>
      ),
    },
    {
      label: 'Active Time',
      value: totalDuration,
      suffix: ' min',
      subtext: totalDuration >= 60 ? `${(totalDuration / 60).toFixed(1)} hrs logged` : 'Cumulative duration',
      icon: (
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <circle cx="12" cy="12" r="10" />
          <polyline points="12 6 12 12 16 14" />
        </svg>
      ),
    },
    {
      label: 'Energy Burned',
      value: totalCalories,
      suffix: ' kcal',
      subtext: `${avgBurnRate} kcal/min average rate`,
      icon: (
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <path d="M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.072-2.143-.224-4.054 2-6 .5 2.5 2 4.9 4 6.5 2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.153.433-2.294 1-3a2.5 2.5 0 0 0 2.5 2.5z" />
        </svg>
      ),
    },
    {
      label: 'Avg Duration',
      value: avgDuration,
      suffix: ' min',
      subtext: totalWorkouts > 0 ? 'Per logged workout' : 'Awaiting logged data',
      icon: (
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <polyline points="22 12 18 12 15 21 9 3 6 12 2 12" />
        </svg>
      ),
    },
  ];

  return (
    <section className="stats-grid animate-fade" aria-label="Workout statistics">
      {stats.map((stat, idx) => (
        <div
          key={stat.label}
          className="stat-card glass-panel"
          style={{ animationDelay: `${idx * 0.04}s` }}
        >
          <div className="stat-card-top">
            <span className="stat-label">{stat.label}</span>
            <span className="stat-icon-badge">{stat.icon}</span>
          </div>
          <div className="stat-value">
            {stat.value}
            {stat.suffix && <span className="stat-suffix">{stat.suffix}</span>}
          </div>
          <span className="stat-subtext">{stat.subtext}</span>
        </div>
      ))}
    </section>
  );
};

export default DashboardStats;
