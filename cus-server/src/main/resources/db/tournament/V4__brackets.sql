CREATE TYPE bracket_format AS ENUM ('OLYMPIC','ROUND');
CREATE TYPE bracket_status AS ENUM ('READY','IN_PROGRESS','COMPLETED','SUBMITTED','CANCELLED');
CREATE TYPE match_stage AS ENUM ('MAIN','BRONZE','TIEBREAK');
CREATE TYPE match_status AS ENUM ('WAITING','READY','BYE','IN_PROGRESS','COMPLETED','CANCELLED');
CREATE TYPE source_outcome AS ENUM ('WINNER','LOSER');
CREATE TABLE brackets (
    id uuid PRIMARY KEY,
    number integer GENERATED ALWAYS AS IDENTITY UNIQUE,
    category_id uuid NOT NULL,
    category_revision_id uuid NOT NULL,
    format bracket_format NOT NULL,
    third_place_match boolean NOT NULL,
    status bracket_status NOT NULL DEFAULT 'READY',
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (category_revision_id,category_id) REFERENCES category_revisions(id,category_id),
    UNIQUE(id,category_revision_id),
    CHECK (format='OLYMPIC' OR NOT third_place_match)
);
CREATE UNIQUE INDEX brackets_one_live_category ON brackets(category_id) WHERE status <> 'CANCELLED';
CREATE TABLE bracket_slots (
    id uuid PRIMARY KEY,
    bracket_id uuid NOT NULL,
    category_revision_id uuid NOT NULL,
    entry_id uuid,
    position integer NOT NULL CHECK(position>0),
    UNIQUE(bracket_id,id), UNIQUE(bracket_id,position), UNIQUE(bracket_id,entry_id),
    FOREIGN KEY (bracket_id,category_revision_id) REFERENCES brackets(id,category_revision_id),
    FOREIGN KEY (category_revision_id,entry_id) REFERENCES category_revision_members(revision_id,entry_id)
);
CREATE TABLE matches (
    id uuid PRIMARY KEY,
    bracket_id uuid NOT NULL REFERENCES brackets(id),
    number integer NOT NULL CHECK(number>0),
    round_number smallint CHECK(round_number>0),
    execution_order integer NOT NULL CHECK(execution_order>0),
    stage match_stage NOT NULL,
    red_bracket_slot_id uuid, blue_bracket_slot_id uuid,
    red_source_match_id uuid, blue_source_match_id uuid,
    red_source_outcome source_outcome, blue_source_outcome source_outcome,
    status match_status NOT NULL,
    accepted_attempt_id uuid, -- FK introduced together with match_attempts
    UNIQUE(bracket_id,id), UNIQUE(bracket_id,number),
    UNIQUE(bracket_id,execution_order) DEFERRABLE INITIALLY DEFERRED,
    FOREIGN KEY (bracket_id,red_bracket_slot_id) REFERENCES bracket_slots(bracket_id,id),
    FOREIGN KEY (bracket_id,blue_bracket_slot_id) REFERENCES bracket_slots(bracket_id,id),
    FOREIGN KEY (bracket_id,red_source_match_id) REFERENCES matches(bracket_id,id),
    FOREIGN KEY (bracket_id,blue_source_match_id) REFERENCES matches(bracket_id,id),
    CHECK ((red_bracket_slot_id IS NOT NULL AND red_source_match_id IS NULL AND red_source_outcome IS NULL) OR
           (red_bracket_slot_id IS NULL AND red_source_match_id IS NOT NULL AND red_source_outcome IS NOT NULL)),
    CHECK ((blue_bracket_slot_id IS NOT NULL AND blue_source_match_id IS NULL AND blue_source_outcome IS NULL) OR
           (blue_bracket_slot_id IS NULL AND blue_source_match_id IS NOT NULL AND blue_source_outcome IS NOT NULL)),
    CHECK (red_bracket_slot_id IS NULL OR blue_bracket_slot_id IS NULL OR red_bracket_slot_id<>blue_bracket_slot_id),
    CHECK (red_source_match_id IS NULL OR red_source_match_id<>id),
    CHECK (blue_source_match_id IS NULL OR blue_source_match_id<>id),
    CHECK (red_source_match_id IS NULL OR blue_source_match_id IS NULL OR red_source_match_id<>blue_source_match_id),
    CHECK ((stage='BRONZE' AND round_number IS NULL) OR stage<>'BRONZE')
);
