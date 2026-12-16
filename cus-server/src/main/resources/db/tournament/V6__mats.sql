CREATE TABLE mats (
    id uuid PRIMARY KEY,
    number integer GENERATED ALWAYS AS IDENTITY UNIQUE,
    name text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 120),
    enabled boolean NOT NULL DEFAULT true
);
ALTER TABLE brackets ADD COLUMN mat_id uuid REFERENCES mats(id),
    ADD COLUMN queue_position integer,
    ADD CONSTRAINT bracket_assignment_pair CHECK ((mat_id IS NULL AND queue_position IS NULL) OR (mat_id IS NOT NULL AND queue_position IS NOT NULL AND queue_position>0)),
    ADD CONSTRAINT bracket_closed_unassigned CHECK (status NOT IN ('SUBMITTED','CANCELLED') OR mat_id IS NULL),
    ADD CONSTRAINT bracket_mat_queue_unique UNIQUE (mat_id,queue_position) DEFERRABLE INITIALLY DEFERRED;
