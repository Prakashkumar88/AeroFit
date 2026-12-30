-- Idempotent PostgreSQL bootstrap & alignment script for AeroFit User Service (Neon / PostgreSQL)
-- Matches com.fitness.userservice.models.User so Hibernate `ddl-auto: validate` passes
-- cleanly on both fresh Neon databases and legacy schemas.

CREATE TABLE IF NOT EXISTS users (
    id VARCHAR(255) PRIMARY KEY,
    keycloak_id VARCHAR(128),
    email VARCHAR(255) NOT NULL,
    password VARCHAR(255),
    first_name VARCHAR(100),
    last_name VARCHAR(100),
    role VARCHAR(20) NOT NULL DEFAULT 'USER',
    created_at TIMESTAMP(6),
    updated_at TIMESTAMP(6)
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS keycloak_id VARCHAR(128);
ALTER TABLE users ADD COLUMN IF NOT EXISTS password VARCHAR(255);
ALTER TABLE users ADD COLUMN IF NOT EXISTS first_name VARCHAR(100);
ALTER TABLE users ADD COLUMN IF NOT EXISTS last_name VARCHAR(100);
ALTER TABLE users ADD COLUMN IF NOT EXISTS role VARCHAR(20) NOT NULL DEFAULT 'USER';
ALTER TABLE users ADD COLUMN IF NOT EXISTS created_at TIMESTAMP(6);
ALTER TABLE users ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP(6);

-- Allow legacy password column to be nullable for OIDC-managed accounts
ALTER TABLE users ALTER COLUMN password DROP NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idx_users_keycloak_id ON users (keycloak_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_email ON users (email);
