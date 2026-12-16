CREATE TYPE access_role AS ENUM ('CHIEF_JUDGE','ARBITER');
CREATE TABLE access_grants (
    id uuid PRIMARY KEY,
    role access_role NOT NULL,
    mat_id uuid REFERENCES mats(id),
    label text NOT NULL CHECK (length(btrim(label)) BETWEEN 1 AND 120),
    code_hash bytea NOT NULL UNIQUE CHECK (octet_length(code_hash)=32),
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    CHECK (expires_at>created_at),
    CHECK ((role='ARBITER')=(mat_id IS NOT NULL))
);
CREATE TABLE access_sessions (
    id uuid PRIMARY KEY,
    grant_id uuid REFERENCES access_grants(id),
    activation_id uuid NOT NULL,
    token_hash bytea NOT NULL CHECK (octet_length(token_hash)=32),
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    UNIQUE(activation_id,token_hash)
);
CREATE INDEX access_sessions_grant_idx ON access_sessions(grant_id);
ALTER TABLE mats ADD COLUMN controller_session_id uuid REFERENCES access_sessions(id);
