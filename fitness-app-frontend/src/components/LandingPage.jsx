import React from 'react';

const LandingPage = ({ onLogin, sessionExpired, authError }) => {
  return (
    <div className="login-backdrop">
      <div className="landing-shell animate-fade">
        <div className="landing-hero-copy">
          <div className="landing-badge">
            <span className="nav-status-dot" aria-hidden="true" />
            <span>OAuth2 PKCE + Async Gemini Coach</span>
          </div>

          <h1 className="landing-title">
            Train with precision. <br />
            Recover with <span className="landing-gradient-text">AI telemetry</span>.
          </h1>

          <p className="landing-subtitle">
            AeroFit logs every session through an event-driven microservices pipeline and delivers structured Gemini coaching insights—recovery guidance, intensity pacing, and next-session progressions—without slowing down your workout capture.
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

          <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.9rem', alignItems: 'center', width: '100%' }}>
            <button
              type="button"
              className="btn-primary"
              style={{ fontSize: '1rem', padding: '0.95rem 1.85rem' }}
              onClick={onLogin}
            >
              <span>Login / Sign Up with Keycloak</span>
              <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                <line x1="5" y1="12" x2="19" y2="12" />
                <polyline points="12 5 19 12 12 19" />
              </svg>
            </button>

            <span style={{ fontSize: '0.8rem', color: 'var(--text-muted)' }}>
              Keycloak SSO · Authorization Code + PKCE
            </span>
          </div>

          <div className="landing-feature-pills">
            <div className="landing-feature-box">
              <strong style={{ fontSize: '0.86rem', color: 'var(--text-primary)' }}>Async Event Pipeline</strong>
              <span style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
                Kafka decoupling keeps workout writes fast even during AI retries.
              </span>
            </div>
            <div className="landing-feature-box">
              <strong style={{ fontSize: '0.86rem', color: 'var(--text-primary)' }}>Schema-Validated Coach</strong>
              <span style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
                Structured observations, improvements, recovery, and safety tips.
              </span>
            </div>
            <div className="landing-feature-box">
              <strong style={{ fontSize: '0.86rem', color: 'var(--text-primary)' }}>Zero-Trust Ownership</strong>
              <span style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
                JWT subject scoping protects your workouts and insights.
              </span>
            </div>
          </div>
        </div>

        <aside className="login-card glass-panel" aria-label="AeroFit workspace preview">
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.65rem' }}>
              <div className="logo-icon-container" aria-hidden="true">A</div>
              <div>
                <div style={{ fontSize: '1.05rem', fontWeight: 800 }}>AeroFit Telemetry</div>
                <div style={{ fontSize: '0.74rem', color: 'var(--text-muted)' }}>Interactive Dashboard Preview</div>
              </div>
            </div>
            <span className="status-badge completed">Sample View</span>
          </div>

          <div
            style={{
              background: 'var(--surface-subtle)',
              border: '1px solid var(--panel-border)',
              borderRadius: '14px',
              padding: '1rem',
            }}
          >
            <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.76rem', color: 'var(--text-muted)', marginBottom: '0.5rem' }}>
              <span>Session Burn Curve (Illustrative)</span>
              <span style={{ color: 'var(--primary-color)', fontWeight: 700 }}>Gemini Schema Output</span>
            </div>
            <svg viewBox="0 0 320 92" width="100%" height="92" role="img" aria-label="Illustrative workout energy curve">
              <defs>
                <linearGradient id="aerofit-hero-fill" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stopColor="var(--primary-color)" stopOpacity="0.38" />
                  <stop offset="100%" stopColor="var(--primary-color)" stopOpacity="0.02" />
                </linearGradient>
              </defs>
              <path
                d="M 8 74 C 46 68, 64 42, 98 48 C 132 54, 154 22, 194 26 C 232 30, 260 12, 312 18 L 312 86 L 8 86 Z"
                fill="url(#aerofit-hero-fill)"
              />
              <path
                d="M 8 74 C 46 68, 64 42, 98 48 C 132 54, 154 22, 194 26 C 232 30, 260 12, 312 18"
                fill="none"
                stroke="var(--primary-color)"
                strokeWidth="3"
                strokeLinecap="round"
              />
              <circle cx="98" cy="48" r="4" fill="var(--primary-color)" />
              <circle cx="194" cy="26" r="4" fill="var(--primary-color)" />
              <circle cx="312" cy="18" r="4.5" fill="var(--accent-color)" />
            </svg>
          </div>

          <div className="ai-coach-banner" style={{ marginTop: 0 }}>
            <div className="ai-coach-icon" aria-hidden="true">AI</div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: '0.35rem' }}>
              <span style={{ fontSize: '0.74rem', fontWeight: 700, textTransform: 'uppercase', letterSpacing: '0.06em', color: 'var(--primary-color)' }}>
                Structured Coaching Output
              </span>
              <p style={{ fontSize: '0.86rem', color: 'var(--text-secondary)', lineHeight: 1.45 }}>
                Log workouts across 10 modalities and track live recommendation states (<code style={{ color: 'var(--primary-color)' }}>PENDING</code>, <code style={{ color: 'var(--primary-color)' }}>COMPLETED</code>, <code style={{ color: 'var(--primary-color)' }}>FAILED</code>) with instant one-click retry.
              </p>
            </div>
          </div>
        </aside>
      </div>
    </div>
  );
};

export default LandingPage;
