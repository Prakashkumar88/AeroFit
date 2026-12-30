import React from 'react';
import { Link, NavLink } from 'react-router';

const Navbar = ({ userEmail, onOpenSettings, onLogout }) => {
  const getInitials = (email) => {
    if (!email) return 'U';
    return email.substring(0, 2).toUpperCase();
  };

  return (
    <header className="navbar-header glass-panel animate-fade">
      <div className="nav-left-group">
        <Link to="/activities" className="logo-brand" aria-label="AeroFit Dashboard">
          <div className="logo-icon-container" aria-hidden="true">
            <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round">
              <path d="M22 12h-4l-3 9L9 3l-3 9H2" />
            </svg>
          </div>
          <span>AeroFit</span>
        </Link>

        <nav className="nav-links" aria-label="Primary navigation">
          <NavLink
            to="/activities"
            className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
          >
            Dashboard
          </NavLink>
          <NavLink
            to="/profile"
            className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
          >
            Profile
          </NavLink>
        </nav>
      </div>

      <div className="nav-actions">
        <span className="nav-status-pill" title="Keycloak OAuth2 PKCE session active">
          <span className="nav-status-dot" aria-hidden="true" />
          <span>PKCE Session</span>
        </span>

        {userEmail && (
          <Link to="/profile" className="nav-user-chip" title="View athlete profile">
            <div className="nav-avatar" aria-hidden="true">
              {getInitials(userEmail)}
            </div>
            <span className="user-email-text">{userEmail}</span>
          </Link>
        )}

        <button
          type="button"
          onClick={onOpenSettings}
          className="btn-secondary nav-btn"
          aria-label="Open appearance settings"
        >
          <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <circle cx="12" cy="12" r="3" />
            <path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z" />
          </svg>
          <span>Theme</span>
        </button>

        <button
          type="button"
          onClick={onLogout}
          className="btn-primary nav-btn"
          aria-label="Log out"
        >
          Logout
        </button>
      </div>
    </header>
  );
};

export default Navbar;
