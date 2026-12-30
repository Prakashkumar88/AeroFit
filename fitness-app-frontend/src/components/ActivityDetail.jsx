import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import {
  extractApiErrorMessage,
  getActivity,
  getActivityDetail,
  retryActivityAi,
} from '../services/api';
import {
  computeBurnRate,
  formatActivityType,
  getActivityColor,
} from '../utils/activityMeta.js';
import ActivityIcon from './ActivityIcon.jsx';

const MAX_AUTO_POLLS = 8;
const AUTO_POLL_INTERVAL_MS = 3000;

const formatDateTime = (value) => {
  if (!value) return 'N/A';
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return 'N/A';
  return parsed.toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
};

const getStatusBadgeInfo = (status) => {
  switch (status) {
    case 'COMPLETED':
      return { className: 'completed', label: 'AI Ready' };
    case 'PROCESSING':
      return { className: 'processing', label: 'Analyzing' };
    case 'FAILED':
    case 'QUEUE_FAILED':
      return { className: 'failed', label: 'AI Failed' };
    case 'PENDING':
    default:
      return { className: 'pending', label: 'Pending' };
  }
};

const resolveRecommendationStatus = (activity, recommendation) => {
  if (recommendation) {
    if (recommendation.status) {
      return recommendation.status;
    }
    const hasContent =
      Boolean(recommendation.summary || recommendation.recommendation) ||
      (Array.isArray(recommendation.observations) && recommendation.observations.length > 0) ||
      (Array.isArray(recommendation.improvements) && recommendation.improvements.length > 0) ||
      (Array.isArray(recommendation.suggestions) && recommendation.suggestions.length > 0) ||
      (Array.isArray(recommendation.recoverySuggestions) && recommendation.recoverySuggestions.length > 0) ||
      (Array.isArray(recommendation.safety) && recommendation.safety.length > 0);
    if (hasContent) {
      return 'COMPLETED';
    }
  }
  return activity?.aiProcessingStatus || 'PENDING';
};

const IntensityGauge = ({ burnRate }) => {
  const numeric = Number(burnRate) || 0;
  const clamped = Math.min(Math.max(numeric / 18, 0), 1);
  const radius = 34;
  const circumference = 2 * Math.PI * radius;
  const offset = circumference * (1 - clamped);
  const intensityLabel =
    numeric >= 12 ? 'High Output' : numeric >= 7 ? 'Moderate Tempo' : numeric > 0 ? 'Steady Zone' : 'N/A';

  return (
    <div
      style={{
        display: 'flex',
        alignItems: 'center',
        gap: '1rem',
        padding: '0.9rem 1rem',
        borderRadius: '14px',
        background: 'var(--surface-subtle)',
        border: '1px solid var(--panel-border)',
        marginTop: '1.25rem',
      }}
    >
      <svg width="82" height="82" viewBox="0 0 84 84" aria-hidden="true" style={{ flexShrink: 0 }}>
        <circle
          cx="42"
          cy="42"
          r={radius}
          fill="none"
          stroke="var(--panel-border-strong)"
          strokeWidth="7"
        />
        <circle
          cx="42"
          cy="42"
          r={radius}
          fill="none"
          stroke="var(--primary-color)"
          strokeWidth="7"
          strokeLinecap="round"
          strokeDasharray={circumference}
          strokeDashoffset={offset}
          transform="rotate(-90 42 42)"
        />
        <text
          x="42"
          y="46"
          textAnchor="middle"
          fill="var(--text-primary)"
          fontSize="13"
          fontWeight="800"
        >
          {burnRate || '0.0'}
        </text>
      </svg>

      <div style={{ display: 'flex', flexDirection: 'column', gap: '0.2rem' }}>
        <span style={{ fontSize: '0.72rem', fontWeight: 700, textTransform: 'uppercase', letterSpacing: '0.06em', color: 'var(--text-muted)' }}>
          Session Burn Rate
        </span>
        <span style={{ fontSize: '1.05rem', fontWeight: 800, color: 'var(--text-primary)' }}>
          {burnRate ? `${burnRate} kcal/min` : 'N/A'}
        </span>
        <span style={{ fontSize: '0.78rem', color: 'var(--primary-color)', fontWeight: 600 }}>
          {intensityLabel}
        </span>
      </div>
    </div>
  );
};

export const RecommendationPanel = ({
  activity,
  recommendation,
  recommendationError,
  pollingCount,
  retrying,
  retryFeedback,
  onRefresh,
  onRetryAi,
}) => {
  const [copied, setCopied] = useState(false);
  const effectiveStatus = resolveRecommendationStatus(activity, recommendation);

  if (recommendationError) {
    return (
      <div className="glass-panel" style={{ padding: '2rem', display: 'flex', flexDirection: 'column', gap: '1rem' }}>
        <div className="alert-banner error" role="alert">
          <span>{recommendationError}</span>
        </div>
        <div>
          <button type="button" className="btn-secondary" onClick={onRefresh}>
            Refresh Status
          </button>
        </div>
      </div>
    );
  }

  if (effectiveStatus === 'FAILED' || effectiveStatus === 'QUEUE_FAILED') {
    const failureReason =
      recommendation?.errorReason ||
      (effectiveStatus === 'QUEUE_FAILED'
        ? 'The AI queue could not accept this workout event right away. Your workout is safely saved.'
        : 'AI Coach could not complete analysis for this workout. Your workout data is safely saved.');

    return (
      <div className="glass-panel recommendation-card">
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '0.75rem', borderBottom: '1px solid var(--panel-border)', paddingBottom: '1rem', flexWrap: 'wrap' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
            <div className="ai-coach-icon">AI</div>
            <div>
              <h3 style={{ fontSize: '1.2rem', fontWeight: 800 }}>AI Analysis Unavailable</h3>
              <span style={{ fontSize: '0.76rem', color: 'var(--text-muted)' }}>
                Workout saved · Analysis needs retry
              </span>
            </div>
          </div>
          <span className="status-badge failed">Failed</span>
        </div>

        <div className="alert-banner error" role="alert">
          <span>{failureReason}</span>
        </div>

        {retryFeedback && (
          <div className={`alert-banner ${retryFeedback.type}`} role="status">
            <span>{retryFeedback.text}</span>
          </div>
        )}

        <div style={{ display: 'flex', gap: '0.75rem', flexWrap: 'wrap' }}>
          <button type="button" className="btn-primary" onClick={onRetryAi} disabled={retrying}>
            {retrying ? 'Requesting Retry...' : 'Retry AI Analysis'}
          </button>
          <button type="button" className="btn-secondary" onClick={onRefresh}>
            Check Status
          </button>
        </div>
      </div>
    );
  }

  if (recommendation && effectiveStatus === 'COMPLETED') {
    const summaryText = recommendation.summary || recommendation.recommendation;
    const hasDedicatedRecovery =
      Array.isArray(recommendation.recoverySuggestions) &&
      recommendation.recoverySuggestions.length > 0;
    const suggestions = Array.isArray(recommendation.suggestions)
      ? recommendation.suggestions.filter(
          (item) => !(hasDedicatedRecovery && typeof item === 'string' && item.startsWith('Recovery: '))
        )
      : [];

    const handleCopyInsights = async () => {
      if (typeof navigator === 'undefined' || !navigator.clipboard) return;
      const lines = [
        `AeroFit AI Coach — ${formatActivityType(activity?.type)} (${activity?.duration} min, ${activity?.caloriesBurned} kcal)`,
        summaryText ? `Summary: ${summaryText}` : '',
        ...(recommendation.observations || []).map((x) => `- Observation: ${x}`),
        ...(recommendation.improvements || []).map((x) => `- Improvement: ${x}`),
        ...suggestions.map((x) => `- Next Workout: ${x}`),
        ...(recommendation.recoverySuggestions || []).map((x) => `- Recovery: ${x}`),
      ].filter(Boolean);

      try {
        await navigator.clipboard.writeText(lines.join('\n'));
        setCopied(true);
        setTimeout(() => setCopied(false), 2000);
      } catch {
        setCopied(false);
      }
    };

    return (
      <div className="glass-panel recommendation-card">
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '0.75rem', borderBottom: '1px solid var(--panel-border)', paddingBottom: '1rem', flexWrap: 'wrap' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
            <div className="ai-coach-icon">AI</div>
            <div>
              <h3 style={{ fontSize: '1.2rem', fontWeight: 800 }}>AI Coach Insights</h3>
              <span style={{ fontSize: '0.76rem', color: 'var(--text-muted)' }}>Generated using Gemini AI</span>
            </div>
          </div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
            <button
              type="button"
              className="preset-chip"
              onClick={handleCopyInsights}
              aria-label="Copy coaching summary"
            >
              {copied ? 'Copied' : 'Copy Summary'}
            </button>
            <span className="status-badge completed">Completed</span>
          </div>
        </div>

        {summaryText && (
          <div className="ai-coach-banner">
            <div style={{ color: 'var(--primary-color)', marginTop: '2px', flexShrink: 0 }}>
              <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4">
                <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z" />
              </svg>
            </div>
            <p style={{ fontSize: '0.98rem', lineHeight: '1.55', color: 'var(--text-primary)', fontWeight: 500 }}>
              &ldquo;{summaryText}&rdquo;
            </p>
          </div>
        )}

        {Array.isArray(recommendation.observations) && recommendation.observations.length > 0 && (
          <div>
            <h4 className="detail-section-title">Workout Observations</h4>
            {recommendation.observations.map((obs, index) => (
              <div key={`obs-${index}`} className="list-item-bullet">
                <div className="bullet-icon improvement">•</div>
                <span>{obs}</span>
              </div>
            ))}
          </div>
        )}

        {Array.isArray(recommendation.improvements) && recommendation.improvements.length > 0 && (
          <div>
            {Array.isArray(recommendation.observations) && recommendation.observations.length > 0 && (
              <div className="divider-line" />
            )}
            <h4 className="detail-section-title">Areas for Improvement</h4>
            {recommendation.improvements.map((improvement, index) => (
              <div key={`imp-${index}`} className="list-item-bullet">
                <div className="bullet-icon improvement">✓</div>
                <span>{improvement}</span>
              </div>
            ))}
          </div>
        )}

        {suggestions.length > 0 && (
          <div>
            <div className="divider-line" />
            <h4 className="detail-section-title">Suggestions for Next Workout</h4>
            {suggestions.map((suggestion, index) => (
              <div key={`sug-${index}`} className="list-item-bullet">
                <div className="bullet-icon suggestion">✦</div>
                <span>{suggestion}</span>
              </div>
            ))}
          </div>
        )}

        {hasDedicatedRecovery && (
          <div>
            <div className="divider-line" />
            <h4 className="detail-section-title">Recovery Suggestions</h4>
            {recommendation.recoverySuggestions.map((recovery, index) => (
              <div key={`rec-${index}`} className="list-item-bullet">
                <div className="bullet-icon suggestion">+</div>
                <span>{recovery}</span>
              </div>
            ))}
          </div>
        )}

        {Array.isArray(recommendation.safety) && recommendation.safety.length > 0 && (
          <div>
            <div className="divider-line" />
            <h4 className="detail-section-title">Safety Guidelines</h4>
            {recommendation.safety.map((safetyItem, index) => (
              <div key={`saf-${index}`} className="list-item-bullet">
                <div className="bullet-icon safety">!</div>
                <span style={{ color: 'var(--text-secondary)' }}>{safetyItem}</span>
              </div>
            ))}
          </div>
        )}

        {recommendation.safetyDisclaimer && (
          <div className="alert-banner info">
            <span>{recommendation.safetyDisclaimer}</span>
          </div>
        )}
      </div>
    );
  }

  const badge = getStatusBadgeInfo(effectiveStatus);
  const pollPercent = Math.min(100, Math.round((pollingCount / MAX_AUTO_POLLS) * 100));

  return (
    <div className="glass-panel" style={{ padding: '2.75rem 2rem', textAlign: 'center', display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '1.1rem' }}>
      <div className="stat-icon-badge" style={{ width: '56px', height: '56px', borderRadius: '50%', animation: 'pulseRing 2s infinite' }}>
        <div className="spinner-lg" style={{ width: '28px', height: '28px' }} aria-hidden="true" />
      </div>

      <span className={`status-badge ${badge.className}`}>{badge.label}</span>

      <div>
        <h4 style={{ fontSize: '1.2rem', fontWeight: 800 }}>
          {effectiveStatus === 'PROCESSING' ? 'AI Analysis In Progress' : 'AI Analysis Pending'}
        </h4>
        <p style={{ fontSize: '0.88rem', color: 'var(--text-muted)', marginTop: '0.35rem', maxWidth: '420px' }}>
          Our AI Coach is analyzing your workout stats.{' '}
          {pollingCount > 0 && pollingCount < MAX_AUTO_POLLS
            ? `Auto-checking status (${pollingCount}/${MAX_AUTO_POLLS})...`
            : 'Click Check Status below if insights do not appear automatically.'}
        </p>
      </div>

      {pollingCount > 0 && pollingCount < MAX_AUTO_POLLS && (
        <div className="poll-progress-track" aria-hidden="true">
          <div className="poll-progress-fill" style={{ width: `${pollPercent}%` }} />
        </div>
      )}

      {retryFeedback && (
        <div className={`alert-banner ${retryFeedback.type}`} role="status">
          <span>{retryFeedback.text}</span>
        </div>
      )}

      <div style={{ display: 'flex', gap: '0.75rem', flexWrap: 'wrap', justifyContent: 'center' }}>
        <button
          type="button"
          className="btn-secondary"
          onClick={onRefresh}
          style={{ fontSize: '0.85rem', padding: '0.55rem 1.25rem' }}
        >
          Check Status
        </button>
        <button
          type="button"
          className="btn-secondary"
          onClick={onRetryAi}
          disabled={retrying}
          style={{ fontSize: '0.85rem', padding: '0.55rem 1.25rem' }}
        >
          {retrying ? 'Requesting Retry...' : 'Re-trigger AI'}
        </button>
      </div>
    </div>
  );
};

export const ActivityDetailView = ({
  activity,
  activityError,
  recommendation,
  recommendationError,
  loading,
  pollingCount,
  retrying,
  retryFeedback,
  onBack,
  onRefresh,
  onRetryAi,
}) => {
  if (loading) {
    return (
      <div className="loading-screen">
        <div className="spinner-lg" />
        <span style={{ color: 'var(--text-secondary)' }}>Loading workout details...</span>
      </div>
    );
  }

  if (activityError || !activity) {
    return (
      <div className="glass-panel animate-fade" style={{ padding: '2.5rem 2rem', textAlign: 'center', maxWidth: '600px', margin: '2rem auto', display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
        <div className="alert-banner error" role="alert">
          <span>{activityError || 'Workout details could not be found.'}</span>
        </div>
        <div style={{ display: 'flex', gap: '0.75rem', justifyContent: 'center' }}>
          <button type="button" className="btn-primary" onClick={onBack}>
            Back to Dashboard
          </button>
          <button type="button" className="btn-secondary" onClick={onRefresh}>
            Retry
          </button>
        </div>
      </div>
    );
  }

  const badge = getStatusBadgeInfo(resolveRecommendationStatus(activity, recommendation));
  const burnRate = computeBurnRate(activity);
  const accent = getActivityColor(activity.type);

  return (
    <div className="main-content animate-fade">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.75rem' }}>
        <button
          type="button"
          onClick={onBack}
          className="btn-secondary"
          style={{ padding: '0.52rem 1.1rem' }}
        >
          <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
            <polyline points="15 18 9 12 15 6" />
          </svg>
          Back to Dashboard
        </button>

        <span style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
          Activity ID: <code>{activity.id}</code>
        </span>
      </div>

      <div className="detail-layout-grid">
        <div className="glass-panel" style={{ padding: '1.75rem', position: 'relative', overflow: 'hidden' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: '0.75rem', marginBottom: '1.25rem', flexWrap: 'wrap' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.85rem' }}>
              <div className="activity-icon-wrap" style={{ color: accent, width: '48px', height: '48px' }}>
                <ActivityIcon type={activity.type} size={24} />
              </div>
              <div>
                <span style={{ fontSize: '0.74rem', fontWeight: 700, color: 'var(--primary-color)', textTransform: 'uppercase', letterSpacing: '0.06em' }}>
                  Workout Entry
                </span>
                <h2 style={{ fontSize: '1.6rem', fontWeight: 800, marginTop: '0.1rem' }}>
                  {formatActivityType(activity.type)}
                </h2>
              </div>
            </div>

            <span className={`status-badge ${badge.className}`}>{badge.label}</span>
          </div>

          <div
            style={{
              fontSize: '0.8rem',
              background: 'var(--surface-subtle)',
              border: '1px solid var(--panel-border)',
              padding: '0.45rem 0.75rem',
              borderRadius: '10px',
              color: 'var(--text-secondary)',
              fontWeight: 600,
              marginBottom: '1.25rem',
            }}
          >
            Recorded: {formatDateTime(activity.startTime || activity.createdAt)}
          </div>

          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: '1rem', borderTop: '1px solid var(--panel-border)', borderBottom: '1px solid var(--panel-border)', padding: '1.25rem 0' }}>
            <div>
              <span style={{ fontSize: '0.76rem', color: 'var(--text-muted)', textTransform: 'uppercase', fontWeight: 700 }}>Duration</span>
              <div style={{ fontSize: '1.6rem', fontWeight: 800, marginTop: '0.2rem' }}>
                {activity.duration}{' '}
                <span style={{ fontSize: '0.92rem', fontWeight: 600, color: 'var(--text-secondary)' }}>min</span>
              </div>
            </div>
            <div>
              <span style={{ fontSize: '0.76rem', color: 'var(--text-muted)', textTransform: 'uppercase', fontWeight: 700 }}>Calories Burned</span>
              <div style={{ fontSize: '1.6rem', fontWeight: 800, marginTop: '0.2rem', color: 'var(--primary-color)' }}>
                {activity.caloriesBurned}{' '}
                <span style={{ fontSize: '0.92rem', fontWeight: 600, color: 'var(--text-secondary)' }}>kcal</span>
              </div>
            </div>
          </div>

          <IntensityGauge burnRate={burnRate} />

          {activity.additionalMetrics && Object.keys(activity.additionalMetrics).length > 0 && (
            <div style={{ marginTop: '1.35rem' }}>
              <h4 style={{ fontSize: '0.82rem', fontWeight: 700, textTransform: 'uppercase', letterSpacing: '0.06em', color: 'var(--text-muted)', marginBottom: '0.7rem' }}>
                Advanced Metrics
              </h4>
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: '0.65rem' }}>
                {Object.entries(activity.additionalMetrics).map(([key, val]) => {
                  if (val === null || val === undefined || val === '') return null;
                  const formattedKey = key.replace(/([A-Z])/g, ' $1').replace(/^./, (str) => str.toUpperCase());
                  return (
                    <div key={key} className="metric-box">
                      <div style={{ fontSize: '0.72rem', color: 'var(--text-muted)', fontWeight: 600 }}>{formattedKey}</div>
                      <div style={{ fontSize: '1.05rem', fontWeight: 700, marginTop: '0.2rem', color: 'var(--text-primary)' }}>
                        {String(val)}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          )}
        </div>

        <RecommendationPanel
          activity={activity}
          recommendation={recommendation}
          recommendationError={recommendationError}
          pollingCount={pollingCount}
          retrying={retrying}
          retryFeedback={retryFeedback}
          onRefresh={onRefresh}
          onRetryAi={onRetryAi}
        />
      </div>
    </div>
  );
};

const ActivityDetail = () => {
  const { id } = useParams();
  const navigate = useNavigate();
  const [activity, setActivity] = useState(null);
  const [activityError, setActivityError] = useState('');
  const [recommendation, setRecommendation] = useState(null);
  const [recommendationError, setRecommendationError] = useState('');
  const [loading, setLoading] = useState(true);
  const [pollingCount, setPollingCount] = useState(0);
  const [retrying, setRetrying] = useState(false);
  const [retryFeedback, setRetryFeedback] = useState(null);
  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  const loadRecommendation = useCallback(async () => {
    try {
      const recResponse = await getActivityDetail(id);
      if (!mountedRef.current) return null;
      setRecommendation(recResponse.data);
      setRecommendationError('');
      return recResponse.data;
    } catch (error) {
      if (!mountedRef.current) return null;
      if (error?.response?.status === 404) {
        setRecommendation(null);
        setRecommendationError('');
        return null;
      }
      setRecommendationError(
        extractApiErrorMessage(error, 'Failed to check AI recommendation status.')
      );
      return null;
    }
  }, [id]);

  const loadAll = useCallback(async () => {
    setLoading(true);
    setActivityError('');
    setRecommendationError('');

    try {
      const actResponse = await getActivity(id);
      if (!mountedRef.current) return;
      setActivity(actResponse.data);
      setLoading(false);
      await loadRecommendation();
    } catch (error) {
      if (!mountedRef.current) return;
      setActivity(null);
      setActivityError(
        extractApiErrorMessage(error, 'Workout details could not be loaded.')
      );
      setLoading(false);
    }
  }, [id, loadRecommendation]);

  useEffect(() => {
    setPollingCount(0);
    setRetryFeedback(null);
    loadAll();
  }, [loadAll]);

  const effectiveStatus = resolveRecommendationStatus(activity, recommendation);
  const shouldPoll =
    !loading &&
    !activityError &&
    Boolean(activity) &&
    !recommendationError &&
    (effectiveStatus === 'PENDING' || effectiveStatus === 'PROCESSING') &&
    pollingCount < MAX_AUTO_POLLS;

  useEffect(() => {
    if (!shouldPoll) return undefined;

    const timer = setTimeout(async () => {
      if (!mountedRef.current) return;
      setPollingCount((prev) => prev + 1);
      await loadRecommendation();
    }, AUTO_POLL_INTERVAL_MS);

    return () => clearTimeout(timer);
  }, [shouldPoll, pollingCount, loadRecommendation]);

  const handleRetryAi = async () => {
    setRetrying(true);
    setRetryFeedback(null);
    try {
      const updated = await retryActivityAi(id);
      if (!mountedRef.current) return;
      setActivity(updated.data);
      setRecommendation((prev) => (prev ? { ...prev, status: 'PENDING', errorReason: null } : null));
      setRecommendationError('');
      setPollingCount(0);
      setRetryFeedback({
        type: 'info',
        text: 'AI analysis has been re-queued. Status will update shortly.',
      });
      await loadRecommendation();
    } catch (error) {
      if (!mountedRef.current) return;
      setRetryFeedback({
        type: 'error',
        text: extractApiErrorMessage(error, 'Could not retry AI analysis right now.'),
      });
    } finally {
      if (mountedRef.current) {
        setRetrying(false);
      }
    }
  };

  return (
    <ActivityDetailView
      activity={activity}
      activityError={activityError}
      recommendation={recommendation}
      recommendationError={recommendationError}
      loading={loading}
      pollingCount={pollingCount}
      retrying={retrying}
      retryFeedback={retryFeedback}
      onBack={() => navigate('/activities')}
      onRefresh={() => {
        setPollingCount(0);
        loadAll();
      }}
      onRetryAi={handleRetryAi}
    />
  );
};

export default ActivityDetail;
