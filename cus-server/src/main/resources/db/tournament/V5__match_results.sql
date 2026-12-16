CREATE TYPE attempt_status AS ENUM ('IN_PROGRESS','FINISHED','CANCELLED');
CREATE TYPE result_outcome AS ENUM ('RED_WIN','BLUE_WIN','DRAW');
CREATE TYPE decision_type AS ENUM ('JUDGES','NO_SHOW','DISQUALIFICATION','WITHDRAWAL','MANUAL_DECISION','EXTRA_ROUND','FIRST_HIT');
CREATE TABLE match_attempts (
 id uuid PRIMARY KEY, match_id uuid NOT NULL REFERENCES matches(id), attempt_number integer NOT NULL CHECK(attempt_number>0),
 red_entry_id uuid NOT NULL REFERENCES entries(id), blue_entry_id uuid NOT NULL REFERENCES entries(id),
 parameters jsonb NOT NULL CHECK(jsonb_typeof(parameters)='object'), started_at timestamptz NOT NULL DEFAULT now(), finished_at timestamptz,
 status attempt_status NOT NULL DEFAULT 'IN_PROGRESS',
 corrected_from_attempt_id uuid,
 UNIQUE(match_id,attempt_number), UNIQUE(match_id,id), CHECK(red_entry_id<>blue_entry_id),
 FOREIGN KEY(match_id,corrected_from_attempt_id) REFERENCES match_attempts(match_id,id),
 CHECK(corrected_from_attempt_id IS NULL OR (corrected_from_attempt_id<>id AND status='FINISHED')),
 CHECK((status='IN_PROGRESS')=(finished_at IS NULL))
);
CREATE UNIQUE INDEX one_running_attempt ON match_attempts(match_id) WHERE status='IN_PROGRESS';
CREATE TABLE match_results (
 attempt_id uuid PRIMARY KEY REFERENCES match_attempts(id), outcome result_outcome NOT NULL,
 red_score smallint CHECK(red_score BETWEEN 0 AND 4), blue_score smallint CHECK(blue_score BETWEEN 0 AND 4),
 decision_type decision_type NOT NULL, fought boolean NOT NULL, comment text,
 CHECK((red_score IS NULL)=(blue_score IS NULL)), CHECK(red_score+blue_score<=4),
 CHECK(fought OR (red_score IS NULL AND outcome<>'DRAW'))
);
ALTER TABLE matches ADD CONSTRAINT accepted_attempt_fk FOREIGN KEY(id,accepted_attempt_id) REFERENCES match_attempts(match_id,id);
CREATE TABLE result_invalidations (
 id uuid PRIMARY KEY, bracket_id uuid NOT NULL REFERENCES brackets(id), match_id uuid NOT NULL,
 attempt_id uuid NOT NULL, reason text NOT NULL CHECK(btrim(reason)<>''), invalidated_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(bracket_id,match_id) REFERENCES matches(bracket_id,id), FOREIGN KEY(match_id,attempt_id) REFERENCES match_attempts(match_id,id), UNIQUE(attempt_id)
);
CREATE TYPE judge_vote AS ENUM ('RED','BLUE','DRAW');
CREATE TABLE judge_results (
 attempt_id uuid NOT NULL REFERENCES match_attempts(id), judge_number smallint NOT NULL CHECK(judge_number>0),
 red_points integer CHECK(red_points>=0), blue_points integer CHECK(blue_points>=0), vote judge_vote NOT NULL,
 PRIMARY KEY(attempt_id,judge_number), CHECK((red_points IS NULL)=(blue_points IS NULL))
);
