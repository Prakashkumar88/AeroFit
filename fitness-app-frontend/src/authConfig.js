const isProdBuild = Boolean(import.meta.env?.PROD);
const keycloakUrl = import.meta.env?.VITE_KEYCLOAK_URL || (isProdBuild ? "" : "http://localhost:8181");
const keycloakRealm = import.meta.env?.VITE_KEYCLOAK_REALM || "fitness-app";
const clientId = import.meta.env?.VITE_KEYCLOAK_CLIENT_ID || "oauth2-pkce-client";
const browserOriginRedirect =
  typeof window !== "undefined" && window.location?.origin
    ? `${window.location.origin}/`
    : "";
const redirectUri =
  import.meta.env?.VITE_REDIRECT_URI ||
  (isProdBuild ? browserOriginRedirect : "http://localhost:5173/");

if (isProdBuild && !keycloakUrl) {
  console.error("VITE_KEYCLOAK_URL is required for production builds.");
}

export const authConfig = {
  clientId,
  authorizationEndpoint: `${keycloakUrl}/realms/${keycloakRealm}/protocol/openid-connect/auth`,
  tokenEndpoint: `${keycloakUrl}/realms/${keycloakRealm}/protocol/openid-connect/token`,
  logoutEndpoint: `${keycloakUrl}/realms/${keycloakRealm}/protocol/openid-connect/logout`,
  logoutRedirect: redirectUri,
  redirectUri,
  scope: "openid profile email",
  storage: "session",
  decodeToken: true,
  autoLogin: false,
  onRefreshTokenExpire: (event) => event.logIn(),
};
