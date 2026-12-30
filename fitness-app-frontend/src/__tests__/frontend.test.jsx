import test from 'node:test';
import assert from 'node:assert/strict';
import React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { configureStore } from '@reduxjs/toolkit';

import authReducer, {
  expireSession,
  logout,
  setCredentials,
} from '../store/authSlice.js';
import { extractApiErrorMessage } from '../services/api.js';
import { authConfig } from '../authConfig.js';
import DashboardStats from '../components/DashboardStats.jsx';
import ActivityForm from '../components/ActivityForm.jsx';
import ActivityList from '../components/ActivityList.jsx';
import Navbar from '../components/Navbar.jsx';
import { ProfileView } from '../components/ProfilePage.jsx';
import { ActivityDetailView } from '../components/ActivityDetail.jsx';
import LandingPage from '../components/LandingPage.jsx';
import WorkoutAnalytics from '../components/WorkoutAnalytics.jsx';

const createTestStore = (preloadedAuth) =>
  configureStore({
    reducer: { auth: authReducer },
    preloadedState: preloadedAuth ? { auth: preloadedAuth } : undefined,
  });

const withProviders = (element, initialEntries = ['/activities']) => {
  const store = createTestStore({
    user: { sub: 'kc-sub-1', email: 'athlete@aerofit.test', given_name: 'Prakash' },
    token: 'header.payload.signature',
    userId: 'kc-sub-1',
    sessionExpired: false,
  });
  return (
    <Provider store={store}>
      <MemoryRouter initialEntries={initialEntries}>{element}</MemoryRouter>
    </Provider>
  );
};

test('authSlice stores credentials in memory and marks sessionExpired on 401', () => {
  const store = createTestStore();
  assert.deepEqual(store.getState().auth, {
    user: null,
    token: null,
    userId: null,
    sessionExpired: false,
  });

  store.dispatch(
    setCredentials({
      token: 'jwt-token-123',
      user: { sub: 'user-kc-1', email: 'a@b.com' },
    })
  );
  assert.equal(store.getState().auth.token, 'jwt-token-123');
  assert.equal(store.getState().auth.userId, 'user-kc-1');
  assert.equal(store.getState().auth.sessionExpired, false);

  store.dispatch(expireSession());
  assert.equal(store.getState().auth.token, null);
  assert.equal(store.getState().auth.user, null);
  assert.equal(store.getState().auth.sessionExpired, true);

  store.dispatch(logout());
  assert.equal(store.getState().auth.sessionExpired, false);
});

test('authConfig configures PKCE session storage and Keycloak endpoints', () => {
  assert.equal(authConfig.clientId, 'oauth2-pkce-client');
  assert.equal(authConfig.storage, 'session');
  assert.match(authConfig.authorizationEndpoint, /\/realms\/fitness-oauth2\/protocol\/openid-connect\/auth$/);
  assert.match(authConfig.tokenEndpoint, /\/realms\/fitness-oauth2\/protocol\/openid-connect\/token$/);
  assert.equal(authConfig.scope, 'openid profile email');
});

test('extractApiErrorMessage maps status codes, validation errors, and network timeouts clearly', () => {
  assert.match(
    extractApiErrorMessage({ response: { status: 401 } }),
    /session has expired/i
  );
  assert.match(
    extractApiErrorMessage({ response: { status: 403 } }),
    /not authorized/i
  );
  assert.match(
    extractApiErrorMessage({ response: { status: 503 } }),
    /temporarily unavailable/i
  );
  assert.equal(
    extractApiErrorMessage({
      response: {
        status: 400,
        data: { fieldErrors: { duration: 'must be at least 1' } },
      },
    }),
    'must be at least 1'
  );
  assert.match(
    extractApiErrorMessage({ request: {} }),
    /unable to reach aerofit/i
  );
  assert.match(
    extractApiErrorMessage({ code: 'ECONNABORTED' }),
    /timed out/i
  );
});

test('DashboardStats computes real workout metrics without fake coach status', () => {
  const html = renderToStaticMarkup(
    <DashboardStats
      activities={[
        { id: '1', duration: 30, caloriesBurned: 250 },
        { id: '2', duration: 60, caloriesBurned: 550 },
      ]}
    />
  );

  assert.match(html, /Total Workouts/);
  assert.match(html, />2</);
  assert.match(html, /90/);
  assert.match(html, /800/);
  assert.match(html, /Avg Duration/);
  assert.match(html, /45/);
  assert.doesNotMatch(html, /AI Coach Status/);
});

test('ActivityList renders loading, error with Retry, empty, and accessible activity cards', () => {
  const loadingHtml = renderToStaticMarkup(
    withProviders(<ActivityList activities={[]} loading={true} />)
  );
  assert.match(loadingHtml, /Fetching workouts\.\.\./);

  const errorHtml = renderToStaticMarkup(
    withProviders(
      <ActivityList
        activities={[]}
        loading={false}
        error="Service temporarily unavailable."
        onRetry={() => {}}
      />
    )
  );
  assert.match(errorHtml, /Service temporarily unavailable/);
  assert.match(errorHtml, /Retry/);

  const emptyHtml = renderToStaticMarkup(
    withProviders(<ActivityList activities={[]} loading={false} />)
  );
  assert.match(emptyHtml, /No Workouts Logged/);

  const populatedHtml = renderToStaticMarkup(
    withProviders(
      <ActivityList
        loading={false}
        activities={[
          {
            id: 'act-1',
            type: 'RUNNING',
            duration: 45,
            caloriesBurned: 420,
            aiProcessingStatus: 'PENDING',
            createdAt: '2026-12-29T10:00:00Z',
          },
        ]}
      />
    )
  );
  assert.match(populatedHtml, /role="button"/);
  assert.match(populatedHtml, /Running/);
  assert.match(populatedHtml, /45 min/);
  assert.match(populatedHtml, /420 kcal/);
});

test('Navbar renders Dashboard and Profile links plus Settings and Logout actions', () => {
  const html = renderToStaticMarkup(
    withProviders(
      <Navbar
        userEmail="athlete@aerofit.test"
        onOpenSettings={() => {}}
        onLogout={() => {}}
      />
    )
  );
  assert.match(html, /href="\/activities"/);
  assert.match(html, /href="\/profile"/);
  assert.match(html, /athlete@aerofit\.test/);
  assert.match(html, /Logout/);
});

test('ActivityForm renders accessible labels and inputs', () => {
  const html = renderToStaticMarkup(<ActivityForm onActivityAdded={() => {}} />);
  assert.match(html, /for="activity-type"/);
  assert.match(html, /for="activity-duration"/);
  assert.match(html, /for="activity-calories"/);
  assert.match(html, /Log Workout/);
});

test('ProfileView renders User Service profile details and Keycloak notice', () => {
  const html = renderToStaticMarkup(
    withProviders(
      <ProfileView
        loading={false}
        error=""
        tokenUser={{ sub: 'kc-sub-1', email: 'athlete@aerofit.test' }}
        profile={{
          id: 'pg-uuid-1',
          keycloakId: 'kc-sub-1',
          email: 'athlete@aerofit.test',
          firstName: 'Prakash',
          lastName: 'Kumar',
          role: 'USER',
          createdAt: '2026-12-01T00:00:00Z',
        }}
      />,
      ['/profile']
    )
  );
  assert.match(html, /Prakash Kumar/);
  assert.match(html, /pg-uuid-1/);
  assert.match(html, /kc-sub-1/);
  assert.match(html, /Authorization Code \+ PKCE/);
});

test('ActivityDetailView renders PENDING, FAILED with Retry, and COMPLETED structured states', () => {
  const baseActivity = {
    id: 'act-99',
    type: 'CYCLING',
    duration: 50,
    caloriesBurned: 480,
    aiProcessingStatus: 'PENDING',
    createdAt: '2026-12-29T10:00:00Z',
  };

  const pendingHtml = renderToStaticMarkup(
    <ActivityDetailView
      activity={baseActivity}
      recommendation={null}
      loading={false}
      pollingCount={2}
      retrying={false}
      onBack={() => {}}
      onRefresh={() => {}}
      onRetryAi={() => {}}
    />
  );
  assert.match(pendingHtml, /AI Analysis Pending/);
  assert.match(pendingHtml, /Auto-checking status \(2\/8\)/);

  const failedHtml = renderToStaticMarkup(
    <ActivityDetailView
      activity={{ ...baseActivity, aiProcessingStatus: 'FAILED' }}
      recommendation={{
        status: 'FAILED',
        errorReason: 'AI quota exhausted. Please try again later.',
      }}
      loading={false}
      pollingCount={0}
      retrying={false}
      onBack={() => {}}
      onRefresh={() => {}}
      onRetryAi={() => {}}
    />
  );
  assert.match(failedHtml, /AI Analysis Unavailable/);
  assert.match(failedHtml, /AI quota exhausted\. Please try again later\./);
  assert.match(failedHtml, /Retry AI Analysis/);

  const completedHtml = renderToStaticMarkup(
    <ActivityDetailView
      activity={baseActivity}
      recommendation={{
        status: 'COMPLETED',
        summary: 'Steady aerobic ride with strong pacing.',
        observations: ['Maintained 50 minutes continuous output.'],
        improvements: ['Include 2x5 min tempo intervals next session.'],
        suggestions: ['30 min recovery spin', 'Recovery: Hydrate with electrolytes'],
        recoverySuggestions: ['Hydrate with electrolytes'],
        safety: ['Keep cadence smooth on climbs.'],
        safetyDisclaimer: 'General fitness guidance only, not medical advice.',
      }}
      loading={false}
      pollingCount={0}
      retrying={false}
      onBack={() => {}}
      onRefresh={() => {}}
      onRetryAi={() => {}}
    />
  );
  assert.match(completedHtml, /Steady aerobic ride with strong pacing\./);
  assert.match(completedHtml, /Workout Observations/);
  assert.match(completedHtml, /Recovery Suggestions/);
  assert.match(completedHtml, /General fitness guidance only, not medical advice\./);
  assert.doesNotMatch(completedHtml, /Recovery: Hydrate with electrolytes/);

  const legacyCompletedHtml = renderToStaticMarkup(
    <ActivityDetailView
      activity={baseActivity}
      recommendation={{
        status: null,
        recommendation: 'Legacy recommendation generated before status tracking.',
        improvements: ['Gradually increase weekly mileage.'],
      }}
      loading={false}
      pollingCount={0}
      retrying={false}
      onBack={() => {}}
      onRefresh={() => {}}
      onRetryAi={() => {}}
    />
  );
  assert.match(legacyCompletedHtml, /AI Ready/);
  assert.match(legacyCompletedHtml, /Legacy recommendation generated before status tracking\./);
  assert.doesNotMatch(legacyCompletedHtml, /AI Analysis Pending/);
});

test('LandingPage renders Keycloak PKCE CTA, sessionExpired banner, and auth error alert', () => {
  const html = renderToStaticMarkup(
    <LandingPage
      onLogin={() => {}}
      sessionExpired={true}
      authError="Access denied"
    />
  );
  assert.match(html, /Login \/ Sign Up with Keycloak/);
  assert.match(html, /Your session expired/);
  assert.match(html, /Authentication error: Access denied/);
});

test('WorkoutAnalytics renders real session trends and modality mix without fabricating empty charts', () => {
  const emptyHtml = renderToStaticMarkup(<WorkoutAnalytics activities={[]} />);
  assert.equal(emptyHtml, '');

  const populatedHtml = renderToStaticMarkup(
    <WorkoutAnalytics
      activities={[
        { id: 'a1', type: 'RUNNING', duration: 40, caloriesBurned: 420, createdAt: '2026-12-29T10:00:00Z' },
        { id: 'a2', type: 'CYCLING', duration: 50, caloriesBurned: 500, createdAt: '2026-12-28T10:00:00Z' },
      ]}
    />
  );
  assert.match(populatedHtml, /Recent Energy Output/);
  assert.match(populatedHtml, /Training Mix/);
  assert.match(populatedHtml, /Running/);
  assert.match(populatedHtml, /Cycling/);
  assert.match(populatedHtml, /420/);
  assert.match(populatedHtml, /500/);
});
