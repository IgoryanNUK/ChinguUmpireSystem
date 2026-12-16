-- Execute in chingu_system only. Database creation is outside Flyway.
CREATE TYPE tournament_status AS ENUM ('DRAFT','ACTIVE','COMPLETED','ARCHIVED');
CREATE TYPE database_state AS ENUM ('CREATING','READY','FAILED');
CREATE TABLE tournaments (
    id uuid PRIMARY KEY,
    database_name text NOT NULL UNIQUE CHECK (database_name = 'tournament_' || replace(id::text, '-', '')),
    name text NOT NULL CHECK (btrim(name) <> ''),
    start_date date NOT NULL,
    end_date date NOT NULL CHECK (end_date >= start_date),
    age_reference_date date NOT NULL,
    location text,
    description text,
    status tournament_status NOT NULL DEFAULT 'DRAFT',
    database_state database_state NOT NULL DEFAULT 'CREATING',
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE system_settings (
    key text PRIMARY KEY,
    value jsonb NOT NULL
);
-- Administrative password hash is provisioned by the application, never seeded here.
-- Active tournament ID is validated by the lifecycle service before switching.
