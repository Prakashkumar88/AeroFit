-- Local PostgreSQL initialization for Docker development
-- The primary database (POSTGRES_DB=neondb) is created automatically by the postgres image.
-- Create a dedicated database for Keycloak persistence so realm/users survive restarts cleanly.
SELECT 'CREATE DATABASE keycloak'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'keycloak')\gexec
