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
          <h2 style={{ fontSize: '1.25rem', fontWeight: 700 }}>Customizer</h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close appearance settings"
            style={{
              background: 'transparent',
              border: 'none',
              color: 'var(--text-secondary)',
              cursor: 'pointer',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              padding: '0.25rem',
              borderRadius: '6px'
            }}
          >
            <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
              <line x1="18" y1="6" x2="6" y2="18"></line>
              <line x1="6" y1="6" x2="18" y2="18"></line>
            </svg>
          </button>
        </div>

        <div className="form-group">
          <span className="form-label">Theme Mode</span>
          <div style={{ display: 'flex', gap: '0.5rem', marginTop: '0.25rem' }}>
            <button
              type="button"
              onClick={() => setTheme('dark')}
              aria-pressed={theme === 'dark'}
              className={`btn-secondary ${theme === 'dark' ? 'active' : ''}`}
              style={{
                flex: 1,
                padding: '0.6rem',
                fontSize: '0.85rem',
                background: theme === 'dark' ? 'var(--primary-color)' : 'transparent',
                color: theme === 'dark' ? '#fff' : 'var(--text-primary)',
                borderColor: theme === 'dark' ? 'var(--primary-color)' : 'var(--panel-border)'
              }}
            >
              Dark Mode
            </button>
            <button
              type="button"
              onClick={() => setTheme('light')}
              aria-pressed={theme === 'light'}
              className={`btn-secondary ${theme === 'light' ? 'active' : ''}`}
              style={{
                flex: 1,
                padding: '0.6rem',
                fontSize: '0.85rem',
                background: theme === 'light' ? 'var(--primary-color)' : 'transparent',
                color: theme === 'light' ? '#fff' : 'var(--text-primary)',
                borderColor: theme === 'light' ? 'var(--primary-color)' : 'var(--panel-border)'
              }}
            >
              Light Mode
            </button>
          </div>
        </div>

        <div className="form-group">
          <span className="form-label">Theme Accent</span>
          <div className="accent-picker">
            {[
              { id: 'emerald', label: 'Emerald', color: '#10b981' },
              { id: 'violet', label: 'Violet', color: '#8b5cf6' },
              { id: 'solar', label: 'Solar', color: '#f59e0b' },
              { id: 'crimson', label: 'Crimson', color: '#ef4444' }
            ].map(item => (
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
          <span className="form-label">Typography (Fonts)</span>
          <div className="font-selector-grid">
            {[
              { id: 'outfit', label: 'Outfit' },
              { id: 'inter', label: 'Inter' },
              { id: 'playfair', label: 'Playfair' },
              { id: 'space', label: 'Space G.' }
            ].map(item => (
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
          <span className="form-label">Animations</span>
          <div className="animation-toggles">
            {[
              { id: 'none', label: 'None' },
              { id: 'subtle', label: 'Subtle' },
              { id: 'expressive', label: 'Expressive' }
            ].map(item => (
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

        <div style={{ marginTop: 'auto', background: 'rgba(0,0,0,0.15)', border: '1px solid var(--panel-border)', padding: '1rem', borderRadius: '10px', fontSize: '0.8rem', color: 'var(--text-muted)' }}>
          <p style={{ marginBottom: '0.5rem', fontWeight: 600, color: 'var(--text-secondary)' }}>AeroFit Customizer</p>
          <p>Theme preferences are stored locally in your browser without affecting authentication state.</p>
        </div>
      </aside>
    </>
  );
};

export default SettingsPanel;
