-- Rules are immutable except for retirement (enabled=false). Replacing rules never deletes history.
CREATE TABLE bout_rules (
    id uuid PRIMARY KEY,
    discipline_id uuid NOT NULL REFERENCES disciplines(id),
    name text NOT NULL CHECK (btrim(name) <> ''),
    parameters jsonb NOT NULL CHECK (jsonb_typeof(parameters) = 'object'),
    UNIQUE (id, discipline_id)
);
CREATE TABLE category_rules (
    id uuid PRIMARY KEY,
    discipline_id uuid NOT NULL REFERENCES disciplines(id),
    name text NOT NULL CHECK (btrim(name) <> ''),
    sex sex NOT NULL,
    age_min smallint NOT NULL CHECK (age_min >= 0),
    age_max smallint NOT NULL CHECK (age_max >= age_min AND age_max <= 120),
    rank_min technical_rank NOT NULL,
    rank_max technical_rank NOT NULL,
    weight_min numeric(6,3) CHECK (weight_min > 0 AND weight_min <> 'NaN'::numeric),
    weight_max numeric(6,3) CHECK (weight_max > 0 AND weight_max <> 'NaN'::numeric),
    bout_rules_id uuid,
    enabled boolean NOT NULL DEFAULT true,
    CHECK (technical_rank_level(rank_min) <= technical_rank_level(rank_max)),
    CHECK (weight_min IS NULL OR weight_max IS NULL OR weight_min < weight_max),
    UNIQUE (id, discipline_id),
    FOREIGN KEY (bout_rules_id, discipline_id) REFERENCES bout_rules(id, discipline_id)
);
CREATE INDEX category_rules_active_idx ON category_rules(discipline_id) WHERE enabled;
