import React, { useCallback, useEffect, useState } from 'react';
import { useSelector } from 'react-redux';
import { Link } from 'react-router';
import { extractApiErrorMessage, getCurrentUserProfile } from '../services/api';

const formatMemberDate = (value) => {
  if (!value) return 'N/A';
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return 'N/A';
  return parsed.toLocaleDateString(undefined, {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
  });
};

export const ProfileView = ({ profile, tokenUser, loading, error, onRetry }) => {
  if (loading) {
    return (
      <div className="loading-screen">
        <div className="spinner-lg" />
        <span style={{ color: 'var(--text-secondary)' }}>Loading your profile...</span>
      </div>
    );
  }

  const displayFirstName = profile?.firstName || tokenUser?.given_name || '';
  const displayLastName = profile?.lastName || tokenUser?.family_name || '';
  const fullName = [displayFirstName, displayLastName].filter(Boolean).join(' ') || tokenUser?.name || 'AeroFit Athlete';
  const email = profile?.email || tokenUser?.email || 'Not provided';

  return (
    <div style={{ maxWidth: '760px', margin: '0 auto', display: 'flex', flexDirection: 'column', gap: '1.5rem' }} className="animate-fade">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.75rem' }}>
        <div>
          <h1 style={{ fontSize: '1.75rem', fontWeight: 800 }}>Athlete Profile</h1>
          <p style={{ color: 'var(--text-secondary)', fontSize: '0.9rem' }}>
            Synced identity details from AeroFit User Service & Keycloak SSO.
          </p>
        </div>
        <Link to="/activities" className="btn-secondary" style={{ textDecoration: 'none' }}>
          Back to Dashboard
        </Link>
      </div>

      {error && (
        <div className="alert-banner error" role="alert">
          <span>{error}</span>
          {onRetry && (
            <button type="button" className="btn-secondary" onClick={onRetry} style={{ marginLeft: 'auto', padding: '0.35rem 0.85rem', fontSize: '0.8rem' }}>
              Retry
            </button>
          )}
        </div>
      )}

      <div className="glass-panel" style={{ padding: '2rem' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', paddingBottom: '1.5rem', borderBottom: '1px solid var(--panel-border)' }}>
          <div
            className="nav-avatar"
            style={{ width: '56px', height: '56px', fontSize: '1.15rem' }}
          >
            {fullName.slice(0, 2).toUpperCase()}
          </div>
          <div>
            <h2 style={{ fontSize: '1.35rem', fontWeight: 800 }}>{fullName}</h2>
            <p style={{ fontSize: '0.9rem', color: 'var(--text-secondary)' }}>{email}</p>
          </div>
        </div>

        <div className="profile-grid">
          <div className="metric-box">
            <div style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>Account Role</div>
            <div style={{ fontSize: '1rem', fontWeight: 700, marginTop: '0.25rem' }}>
              {profile?.role || 'USER'}
            </div>
          </div>

          <div className="metric-box">
            <div style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>Member Since</div>
            <div style={{ fontSize: '1rem', fontWeight: 700, marginTop: '0.25rem' }}>
              {formatMemberDate(profile?.createdAt)}
            </div>
          </div>

          <div className="metric-box">
            <div style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>User Service ID</div>
            <div style={{ fontSize: '0.88rem', fontWeight: 600, marginTop: '0.25rem', wordBreak: 'break-all' }}>
              {profile?.id || 'Pending sync'}
            </div>
          </div>

          <div className="metric-box">
            <div style={{ fontSize: '0.75rem', color: 'var(--text-muted)' }}>Keycloak Subject (sub)</div>
            <div style={{ fontSize: '0.88rem', fontWeight: 600, marginTop: '0.25rem', wordBreak: 'break-all' }}>
              {profile?.keycloakId || tokenUser?.sub || 'N/A'}
            </div>
          </div>
        </div>

        <div className="alert-banner info" style={{ marginTop: '1.5rem' }}>
          <span>
            Authentication and password management are handled securely by Keycloak using OAuth 2.0 Authorization Code + PKCE.
          </span>
        </div>
      </div>
    </div>
  );
};

const ProfilePage = () => {
  const tokenUser = useSelector((state) => state.auth.user);
  const [profile, setProfile] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const loadProfile = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const response = await getCurrentUserProfile();
      setProfile(response.data);
    } catch (err) {
      setError(extractApiErrorMessage(err, 'Unable to load your profile from User Service.'));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadProfile();
  }, [loadProfile]);

  return (
    <ProfileView
      profile={profile}
      tokenUser={tokenUser}
      loading={loading}
      error={error}
      onRetry={loadProfile}
    />
  );
};

export default ProfilePage;
