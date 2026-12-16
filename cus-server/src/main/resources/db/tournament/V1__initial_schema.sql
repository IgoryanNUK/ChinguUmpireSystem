-- Execute in each tournament database, not in chingu_system.
CREATE TYPE technical_rank AS ENUM ('BEGINNER','GUP_10','GUP_9','GUP_8','GUP_7','GUP_6','GUP_5','GUP_4','GUP_3','GUP_2','GUP_1','DAN_1','DAN_2','DAN_3','DAN_4','DAN_5','DAN_6','DAN_7','DAN_8','DAN_9');
CREATE FUNCTION technical_rank_level(r technical_rank) RETURNS integer
LANGUAGE sql IMMUTABLE STRICT AS $$
    SELECT CASE WHEN r = 'BEGINNER' THEN 1 ELSE
        CASE WHEN r::text LIKE 'GUP_%' THEN 11 - split_part(r::text, '_', 2)::integer
             ELSE 10 + split_part(r::text, '_', 2)::integer END END;
$$;
CREATE TYPE sex AS ENUM ('MALE','FEMALE');
CREATE TYPE athlete_status AS ENUM ('ACTIVE','NO_SHOW','DISQUALIFIED','WITHDRAWN');
CREATE TYPE entry_status AS ENUM ('REGISTERED','ADMITTED','NO_SHOW','DISQUALIFIED','WITHDRAWN');
CREATE TYPE medical_status AS ENUM ('UNKNOWN','ADMITTED','NOT_ADMITTED');
CREATE TYPE participant_type AS ENUM ('INDIVIDUAL','TEAM');
CREATE TABLE tournament_settings (
    key text PRIMARY KEY,
    value jsonb NOT NULL,
    CHECK (key <> 'audit_enabled' OR jsonb_typeof(value) = 'boolean'),
    CHECK (key <> 'result_detail' OR value IN ('"BASIC"'::jsonb,'"DETAILED"'::jsonb,'"DEBUG"'::jsonb)),
    CHECK (key <> 'third_place_match' OR jsonb_typeof(value) = 'boolean')
);
INSERT INTO tournament_settings (key,value) VALUES
    ('audit_enabled','false'), ('result_detail','"BASIC"');
-- third_place_match is chosen explicitly when configuring a tournament.
CREATE TABLE clubs (
    id uuid PRIMARY KEY,
    name text NOT NULL CHECK (btrim(name) <> ''),
    short_name text,
    region text
);
CREATE TABLE coaches (
    id uuid PRIMARY KEY,
    last_name text NOT NULL CHECK (btrim(last_name) <> ''),
    first_name text NOT NULL CHECK (btrim(first_name) <> ''),
    middle_name text
);
CREATE TABLE athletes (
    id uuid PRIMARY KEY,
    last_name text NOT NULL CHECK (btrim(last_name) <> ''),
    first_name text NOT NULL CHECK (btrim(first_name) <> ''),
    middle_name text,
    birth_date date NOT NULL,
    sex sex NOT NULL,
    technical_rank technical_rank NOT NULL,
    sport_rank text,
    declared_weight numeric(6,3) CHECK (declared_weight > 0 AND declared_weight <> 'NaN'::numeric),
    measured_weight numeric(6,3) CHECK (measured_weight > 0 AND measured_weight <> 'NaN'::numeric),
    club_id uuid NOT NULL REFERENCES clubs(id),
    coach_id uuid REFERENCES coaches(id),
    medical_status medical_status NOT NULL DEFAULT 'UNKNOWN',
    status athlete_status NOT NULL DEFAULT 'ACTIVE',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX athletes_club_idx ON athletes(club_id);
CREATE INDEX athletes_coach_idx ON athletes(coach_id);
CREATE FUNCTION set_athlete_updated_at() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$;
CREATE TRIGGER athletes_touch BEFORE UPDATE ON athletes FOR EACH ROW EXECUTE FUNCTION set_athlete_updated_at();
CREATE TABLE disciplines (
    id uuid PRIMARY KEY,
    code text NOT NULL UNIQUE CHECK (btrim(code) <> ''),
    name text NOT NULL CHECK (btrim(name) <> ''),
    participant_type participant_type NOT NULL DEFAULT 'INDIVIDUAL',
    enabled boolean NOT NULL DEFAULT true,
    UNIQUE (id, participant_type)
);
CREATE TABLE entries (
    id uuid PRIMARY KEY,
    athlete_id uuid NOT NULL REFERENCES athletes(id),
    discipline_id uuid NOT NULL,
    participant_type participant_type NOT NULL DEFAULT 'INDIVIDUAL' CHECK (participant_type = 'INDIVIDUAL'),
    status entry_status NOT NULL DEFAULT 'REGISTERED',
    UNIQUE (athlete_id, discipline_id),
    UNIQUE (id, discipline_id),
    FOREIGN KEY (discipline_id, participant_type) REFERENCES disciplines(id, participant_type)
);
CREATE INDEX entries_discipline_idx ON entries(discipline_id);
INSERT INTO disciplines(id,code,name) VALUES
    ('00000000-0000-4000-8000-000000000001','TUL','Туль'),
    ('00000000-0000-4000-8000-000000000002','SPARRING','Массоги');
-- UUIDs of newly created domain records are supplied by Java.
-- Cross-database checks (e.g. birth_date <= age_reference_date) belong to the lifecycle/domain service.
