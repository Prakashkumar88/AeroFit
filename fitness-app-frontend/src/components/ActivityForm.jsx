import React, { useState } from 'react';
import { addActivity, extractApiErrorMessage } from '../services/api';
import { ACTIVITY_TYPES } from '../utils/activityMeta.js';
import ActivityIcon from './ActivityIcon.jsx';

const QUICK_MODALITY_PILLS = ACTIVITY_TYPES.slice(0, 6);
const DURATION_PRESETS = [20, 30, 45, 60];

const ActivityForm = ({ onActivityAdded }) => {
  const [type, setType] = useState('RUNNING');
  const [duration, setDuration] = useState('');
  const [caloriesBurned, setCaloriesBurned] = useState('');
  const [showAdvanced, setShowAdvanced] = useState(false);
  const [metrics, setMetrics] = useState({});
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');
  const [feedbackBanner, setFeedbackBanner] = useState(null);

  const handleMetricChange = (key, value) => {
    setMetrics((prev) => ({
      ...prev,
      [key]: value,
    }));
  };

  const selectActivityType = (nextType) => {
    setType(nextType);
    setMetrics({});
  };

  const validateInputs = () => {
    const parsedDuration = Number(duration);
    const parsedCalories = Number(caloriesBurned);

    if (!Number.isInteger(parsedDuration) || parsedDuration < 1 || parsedDuration > 1440) {
      return 'Duration must be a whole number between 1 and 1440 minutes.';
    }
    if (caloriesBurned === '' || !Number.isInteger(parsedCalories) || parsedCalories < 0 || parsedCalories > 50000) {
      return 'Calories burned must be a whole number between 0 and 50,000 kcal.';
    }
    return '';
  };

  const parsedDur = Number(duration);
  const parsedCal = Number(caloriesBurned);
  const liveBurnRate =
    parsedDur > 0 && caloriesBurned !== '' && parsedCal >= 0
      ? (parsedCal / parsedDur).toFixed(1)
      : null;

  const handleSubmit = async (e) => {
    e.preventDefault();
    setErrorMessage('');
    setFeedbackBanner(null);

    const validationError = validateInputs();
    if (validationError) {
      setErrorMessage(validationError);
      return;
    }

    setSubmitting(true);
    try {
      const cleanedMetrics = Object.fromEntries(
        Object.entries(metrics).filter(([, val]) => val !== '' && val !== null && val !== undefined)
      );

      const payload = {
        type,
        duration: parseInt(duration, 10),
        caloriesBurned: parseInt(caloriesBurned, 10),
        startTime: new Date().toISOString(),
        additionalMetrics: cleanedMetrics,
      };

      const response = await addActivity(payload);
      const created = response?.data;

      if (onActivityAdded) {
        onActivityAdded(created);
      }

      setDuration('');
      setCaloriesBurned('');
      setMetrics({});
      setShowAdvanced(false);

      if (created?.aiProcessingStatus === 'QUEUE_FAILED') {
        setFeedbackBanner({
          variant: 'warning',
          text: 'Workout saved, but AI Coach queuing failed. Open the workout card to retry AI analysis.',
        });
      } else {
        setFeedbackBanner({
          variant: 'success',
          text: 'Workout logged! AI Coach analysis is pending.',
        });
      }
    } catch (error) {
      setErrorMessage(extractApiErrorMessage(error, 'Failed to log workout. Please try again.'));
    } finally {
      setSubmitting(false);
    }
  };

  const renderMetricFields = () => {
    switch (type) {
      case 'RUNNING':
      case 'WALKING':
        return (
          <>
            <div className="form-group">
              <label className="form-label" htmlFor="metric-distance">Distance (km)</label>
              <input
                id="metric-distance"
                type="number"
                step="0.1"
                min="0"
                className="form-input"
                value={metrics.distance || ''}
                onChange={(e) => handleMetricChange('distance', e.target.value)}
                placeholder="e.g. 5.2"
              />
            </div>
            <div className="form-group">
              <label className="form-label" htmlFor="metric-secondary">
                {type === 'RUNNING' ? 'Pace (min/km)' : 'Steps'}
              </label>
              <input
                id="metric-secondary"
                type={type === 'RUNNING' ? 'text' : 'number'}
                min={type === 'RUNNING' ? undefined : '0'}
                className="form-input"
                value={type === 'RUNNING' ? (metrics.pace || '') : (metrics.steps || '')}
                onChange={(e) => handleMetricChange(type === 'RUNNING' ? 'pace' : 'steps', e.target.value)}
                placeholder={type === 'RUNNING' ? 'e.g. 5:30' : 'e.g. 8000'}
              />
            </div>
          </>
        );
      case 'CYCLING':
        return (
          <>
            <div className="form-group">
              <label className="form-label" htmlFor="metric-cycling-distance">Distance (km)</label>
              <input
                id="metric-cycling-distance"
                type="number"
                step="0.1"
                min="0"
                className="form-input"
                value={metrics.distance || ''}
                onChange={(e) => handleMetricChange('distance', e.target.value)}
                placeholder="e.g. 20.5"
              />
            </div>
            <div className="form-group">
              <label className="form-label" htmlFor="metric-cycling-speed">Avg Speed (km/h)</label>
              <input
                id="metric-cycling-speed"
                type="number"
                step="0.5"
                min="0"
                className="form-input"
                value={metrics.avgSpeed || ''}
                onChange={(e) => handleMetricChange('avgSpeed', e.target.value)}
                placeholder="e.g. 22.4"
              />
            </div>
          </>
        );
      case 'WEIGHT_TRAINING':
        return (
          <>
            <div className="form-group">
              <label className="form-label" htmlFor="metric-sets-reps">Sets × Reps</label>
              <input
                id="metric-sets-reps"
                type="text"
                className="form-input"
                value={metrics.setsReps || ''}
                onChange={(e) => handleMetricChange('setsReps', e.target.value)}
                placeholder="e.g. 4x10"
              />
            </div>
            <div className="form-group">
              <label className="form-label" htmlFor="metric-weight">Total Weight (kg)</label>
              <input
                id="metric-weight"
                type="number"
                min="0"
                className="form-input"
                value={metrics.weight || ''}
                onChange={(e) => handleMetricChange('weight', e.target.value)}
                placeholder="e.g. 60"
              />
            </div>
          </>
        );
      case 'SWIMMING':
        return (
          <>
            <div className="form-group">
              <label className="form-label" htmlFor="metric-laps">Laps</label>
              <input
                id="metric-laps"
                type="number"
                min="0"
                className="form-input"
                value={metrics.laps || ''}
                onChange={(e) => handleMetricChange('laps', e.target.value)}
                placeholder="e.g. 20"
              />
            </div>
            <div className="form-group">
              <label className="form-label" htmlFor="metric-pool-length">Pool Length (m)</label>
              <input
                id="metric-pool-length"
                type="number"
                min="0"
                className="form-input"
                value={metrics.poolLength || ''}
                onChange={(e) => handleMetricChange('poolLength', e.target.value)}
                placeholder="e.g. 25"
              />
            </div>
          </>
        );
      case 'YOGA':
        return (
          <div className="form-group metric-span-2">
            <label className="form-label" htmlFor="metric-yoga-style">Yoga Style / Focus</label>
            <input
              id="metric-yoga-style"
              type="text"
              className="form-input"
              value={metrics.style || ''}
              onChange={(e) => handleMetricChange('style', e.target.value)}
              placeholder="e.g. Vinyasa Flow, Flexibility"
            />
          </div>
        );
      case 'HIIT':
      case 'CARDIO':
        return (
          <div className="form-group metric-span-2">
            <label className="form-label" htmlFor="metric-heart-rate">Average Heart Rate (bpm)</label>
            <input
              id="metric-heart-rate"
              type="number"
              min="30"
              max="240"
              className="form-input"
              value={metrics.heartRate || ''}
              onChange={(e) => handleMetricChange('heartRate', e.target.value)}
              placeholder="e.g. 145"
            />
          </div>
        );
      default:
        return (
          <div className="form-group metric-span-2">
            <label className="form-label" htmlFor="metric-notes">Workout Notes</label>
            <input
              id="metric-notes"
              type="text"
              className="form-input"
              value={metrics.notes || ''}
              onChange={(e) => handleMetricChange('notes', e.target.value)}
              placeholder="e.g. Outdoor workout, sunny day"
            />
          </div>
        );
    }
  };

  return (
    <section className="activity-form-panel glass-panel animate-slide-up" aria-labelledby="track-activity-heading">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1.1rem' }}>
        <h2 id="track-activity-heading" style={{ fontSize: '1.15rem', fontWeight: 800, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
          <span className="stat-icon-badge" style={{ width: '30px', height: '30px' }}>
            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
              <path d="M12 20h9" />
              <path d="M16.5 3.5a2.121 2.121 0 0 1 3 3L7 19l-4 1 1-4L16.5 3.5z" />
            </svg>
          </span>
          Track Activity
        </h2>
        <span style={{ fontSize: '0.72rem', fontWeight: 700, color: 'var(--primary-color)', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
          Kafka Async
        </span>
      </div>

      {errorMessage && (
        <div className="alert-banner error" role="alert" style={{ marginBottom: '1rem' }}>
          {errorMessage}
        </div>
      )}

      {feedbackBanner && (
        <div className={`alert-banner ${feedbackBanner.variant}`} role="status" aria-live="polite" style={{ marginBottom: '1rem' }}>
          {feedbackBanner.text}
        </div>
      )}

      <form onSubmit={handleSubmit} noValidate>
        <div className="form-group">
          <span className="form-label">Quick Modality</span>
          <div className="modality-pill-grid" role="group" aria-label="Quick workout type selection">
            {QUICK_MODALITY_PILLS.map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => selectActivityType(item.id)}
                className={`modality-pill ${type === item.id ? 'active' : ''}`}
                aria-pressed={type === item.id}
              >
                <ActivityIcon type={item.id} size={15} />
                <span>{item.label}</span>
              </button>
            ))}
          </div>

          <label className="form-label" htmlFor="activity-type" style={{ marginTop: '0.25rem' }}>
            Activity Type
          </label>
          <select
            id="activity-type"
            className="form-select"
            value={type}
            onChange={(e) => selectActivityType(e.target.value)}
          >
            {ACTIVITY_TYPES.map((item) => (
              <option key={item.id} value={item.id}>
                {item.label}
              </option>
            ))}
          </select>
        </div>

        <div className="form-group">
          <label className="form-label" htmlFor="activity-duration">Duration (Minutes)</label>
          <input
            id="activity-duration"
            type="number"
            className="form-input"
            required
            min="1"
            max="1440"
            value={duration}
            onChange={(e) => setDuration(e.target.value)}
            placeholder="e.g. 45"
          />
          <div className="preset-chip-row" aria-label="Duration quick presets">
            {DURATION_PRESETS.map((mins) => (
              <button
                key={mins}
                type="button"
                className={`preset-chip ${String(duration) === String(mins) ? 'active' : ''}`}
                onClick={() => setDuration(String(mins))}
              >
                {mins}m
              </button>
            ))}
          </div>
        </div>

        <div className="form-group">
          <label className="form-label" htmlFor="activity-calories">Calories Burned (kcal)</label>
          <input
            id="activity-calories"
            type="number"
            className="form-input"
            required
            min="0"
            max="50000"
            value={caloriesBurned}
            onChange={(e) => setCaloriesBurned(e.target.value)}
            placeholder="e.g. 350"
          />
        </div>

        <div className="intensity-preview-strip">
          <span style={{ color: 'var(--text-muted)', fontWeight: 600 }}>Estimated Burn Rate</span>
          <span style={{ color: liveBurnRate ? 'var(--primary-color)' : 'var(--text-muted)', fontWeight: 700 }}>
            {liveBurnRate ? `${liveBurnRate} kcal/min` : 'Enter duration & calories'}
          </span>
        </div>

        <div style={{ marginBottom: '1rem' }}>
          <button
            type="button"
            onClick={() => setShowAdvanced(!showAdvanced)}
            aria-expanded={showAdvanced}
            aria-controls="advanced-metrics-panel"
            style={{
              background: 'transparent',
              border: 'none',
              color: 'var(--text-secondary)',
              fontSize: '0.84rem',
              fontWeight: 700,
              cursor: 'pointer',
              display: 'flex',
              alignItems: 'center',
              gap: '0.35rem',
              padding: '0.25rem 0',
              fontFamily: 'inherit',
            }}
          >
            <svg
              width="15"
              height="15"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="2.5"
              aria-hidden="true"
              style={{
                transform: showAdvanced ? 'rotate(90deg)' : 'rotate(0deg)',
                transition: 'transform var(--transition-duration) var(--transition-easing)',
              }}
            >
              <polyline points="9 18 15 12 9 6" />
            </svg>
            Advanced Metrics (Optional)
          </button>

          <div id="advanced-metrics-panel" className={`metrics-collapsible ${showAdvanced ? 'open' : ''}`}>
            <div className="metrics-input-grid">{renderMetricFields()}</div>
          </div>
        </div>

        <button type="submit" disabled={submitting} className="btn-primary" style={{ width: '100%' }}>
          {submitting ? (
            <>
              <span className="spinner-inline" aria-hidden="true" />
              Adding Workout...
            </>
          ) : (
            'Log Workout'
          )}
        </button>
      </form>
    </section>
  );
};

export default ActivityForm;
