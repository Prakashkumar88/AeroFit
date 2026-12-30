import React, { useEffect, useState } from 'react';

const SettingsPanel = ({ isOpen, onClose }) => {
  const [theme, setTheme] = useState(localStorage.getItem('af-theme') || 'dark');
  const [accent, setAccent] = useState(localStorage.getItem('af-accent') || 'emerald');
  const [font, setFont] = useState(localStorage.getItem('af-font') || 'outfit');
  const [animation, setAnimation] = useState(localStorage.getItem('af-animation') || 'expressive');

  useEffect(() => {
    const root = document.documentElement;

    root.classList.remove('theme-dark', 'theme-light');
    root.classList.add(`theme-${theme}`);
    localStorage.setItem('af-theme', theme);

    root.classList.remove('accent-emerald', 'accent-violet', 'accent-solar', 'accent-crimson');
    root.classList.add(`accent-${accent}`);
    localStorage.setItem('af-accent', accent);

    root.classList.remove('font-outfit', 'font-inter', 'font-playfair', 'font-space');
    root.classList.add(`font-${font}`);
    localStorage.setItem('af-font', font);

    root.classList.remove('anim-none', 'anim-subtle', 'anim-expressive');
    root.classList.add(`anim-${animation}`);
    localStorage.setItem('af-animation', animation);
  }, [theme, accent, font, animation]);

  useEffect(() => {
    if (!isOpen) return undefined;
    const handleKeyDown = (event) => {
      if (event.key === 'Escape') {
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, onClose]);

  return (
    <>
      <div
        className={`settings-backdrop ${isOpen ? 'open' : ''}`}
        onClick={onClose}
        aria-hidden="true"
      />

      <aside
        className={`settings-drawer glass-panel ${isOpen ? 'open' : ''}`}
        role="dialog"
        aria-modal="true"
        aria-label="Appearance settings"
        aria-hidden={!isOpen}
      >
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', borderBottom: '1px solid var(--panel-border)', paddingBottom: '1rem' }}>
          <div>
            <h2 style={{ fontSize: '1.2rem', fontWeight: 800 }}>Theme Customizer</h2>
            <span style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>Personalize telemetry appearance</span>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close appearance settings"
            className="btn-secondary"
            style={{ padding: '0.35rem', borderRadius: '8px' }}
          >
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
              <line x1="18" y1="6" x2="6" y2="18" />
              <line x1="6" y1="6" x2="18" y2="18" />
            </svg>
          </button>
        </div>

        <div className="form-group">
          <span className="form-label">Surface Mode</span>
          <div style={{ display: 'flex', gap: '0.5rem', marginTop: '0.25rem' }}>
            <button
              type="button"
              onClick={() => setTheme('dark')}
              aria-pressed={theme === 'dark'}
              className="btn-secondary"
              style={{
                flex: 1,
                padding: '0.6rem',
                fontSize: '0.84rem',
                background: theme === 'dark' ? 'var(--primary-color)' : 'var(--surface-subtle)',
                color: theme === 'dark' ? '#fff' : 'var(--text-primary)',
                borderColor: theme === 'dark' ? 'var(--primary-color)' : 'var(--panel-border)',
              }}
            >
              Carbon Dark
            </button>
            <button
              type="button"
              onClick={() => setTheme('light')}
              aria-pressed={theme === 'light'}
              className="btn-secondary"
              style={{
                flex: 1,
                padding: '0.6rem',
                fontSize: '0.84rem',
                background: theme === 'light' ? 'var(--primary-color)' : 'var(--surface-subtle)',
                color: theme === 'light' ? '#fff' : 'var(--text-primary)',
                borderColor: theme === 'light' ? 'var(--primary-color)' : 'var(--panel-border)',
              }}
            >
              Kinetic Light
            </button>
          </div>
        </div>

        <div className="form-group">
          <span className="form-label">Accent Color</span>
          <div className="accent-picker">
            {[
              { id: 'emerald', label: 'Emerald', color: '#10b981' },
              { id: 'violet', label: 'Violet', color: '#8b5cf6' },
              { id: 'solar', label: 'Solar', color: '#f59e0b' },
              { id: 'crimson', label: 'Crimson', color: '#ef4444' },
            ].map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => setAccent(item.id)}
                aria-label={`${item.label} accent`}
                aria-pressed={accent === item.id}
                className={`accent-dot ${accent === item.id ? 'active' : ''}`}
                style={{ backgroundColor: item.color }}
                title={`${item.label} accent`}
              />
            ))}
          </div>
        </div>

        <div className="form-group">
          <span className="form-label">Typography</span>
          <div className="font-selector-grid">
            {[
              { id: 'outfit', label: 'Outfit' },
              { id: 'inter', label: 'Inter' },
              { id: 'playfair', label: 'Playfair' },
              { id: 'space', label: 'Space G.' },
            ].map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => setFont(item.id)}
                aria-pressed={font === item.id}
                className={`font-pill ${font === item.id ? 'active' : ''}`}
              >
                {item.label}
              </button>
            ))}
          </div>
        </div>

        <div className="form-group">
          <span className="form-label">Motion Profile</span>
          <div className="animation-toggles">
            {[
              { id: 'none', label: 'None' },
              { id: 'subtle', label: 'Subtle' },
              { id: 'expressive', label: 'Expressive' },
            ].map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => setAnimation(item.id)}
                aria-pressed={animation === item.id}
                className={`anim-button ${animation === item.id ? 'active' : ''}`}
              >
                {item.label}
              </button>
            ))}
          </div>
        </div>

        <div style={{ marginTop: 'auto', background: 'var(--surface-subtle)', border: '1px solid var(--panel-border)', padding: '1rem', borderRadius: '12px', fontSize: '0.8rem', color: 'var(--text-muted)' }}>
          <p style={{ marginBottom: '0.35rem', fontWeight: 700, color: 'var(--text-secondary)' }}>AeroFit Customizer</p>
          <p>Preferences save locally in your browser without modifying session tokens.</p>
        </div>
      </aside>
    </>
  );
};

export default SettingsPanel;
