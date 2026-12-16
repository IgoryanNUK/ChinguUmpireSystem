CREATE TYPE assignment_type AS ENUM ('AUTOMATIC','MANUAL');
CREATE TABLE categories (
    id uuid PRIMARY KEY,
    discipline_id uuid NOT NULL REFERENCES disciplines(id),
    source_rule_id uuid,
    name text NOT NULL CHECK (btrim(name) <> ''),
    sex sex NOT NULL,
    age_min smallint NOT NULL CHECK (age_min >= 0),
    age_max smallint NOT NULL CHECK (age_max >= age_min AND age_max <= 120),
    rank_min technical_rank NOT NULL,
    rank_max technical_rank NOT NULL,
    weight_min numeric(6,3) CHECK (weight_min > 0 AND weight_min <> 'NaN'::numeric),
    weight_max numeric(6,3) CHECK (weight_max > 0 AND weight_max <> 'NaN'::numeric),
    bout_rules_id uuid,
    approved_revision_id uuid,
    auto_fill boolean NOT NULL DEFAULT false,
    archived boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (id,discipline_id),
    FOREIGN KEY (source_rule_id,discipline_id) REFERENCES category_rules(id,discipline_id),
    FOREIGN KEY (bout_rules_id,discipline_id) REFERENCES bout_rules(id,discipline_id),
    CHECK (technical_rank_level(rank_min) <= technical_rank_level(rank_max)),
    CHECK (weight_min IS NULL OR weight_max IS NULL OR weight_min < weight_max),
    CHECK (NOT archived OR (approved_revision_id IS NULL AND NOT auto_fill))
);
CREATE INDEX categories_discipline_idx ON categories(discipline_id) WHERE NOT archived;
CREATE TABLE category_members (
    entry_id uuid PRIMARY KEY,
    discipline_id uuid NOT NULL,
    category_id uuid,
    original_rule_id uuid,
    assignment_type assignment_type NOT NULL,
    override_reason text,
    assigned_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (entry_id,discipline_id) REFERENCES entries(id,discipline_id),
    FOREIGN KEY (category_id,discipline_id) REFERENCES categories(id,discipline_id),
    FOREIGN KEY (original_rule_id,discipline_id) REFERENCES category_rules(id,discipline_id),
    CHECK (override_reason IS NULL OR btrim(override_reason) <> ''),
    CHECK (assignment_type <> 'AUTOMATIC' OR (category_id IS NOT NULL AND original_rule_id IS NOT NULL))
);
CREATE INDEX category_members_category_idx ON category_members(category_id);
CREATE TABLE category_revisions (
    id uuid PRIMARY KEY,
    category_id uuid NOT NULL,
    discipline_id uuid NOT NULL,
    revision_number integer NOT NULL CHECK (revision_number > 0),
    parameters jsonb NOT NULL CHECK (jsonb_typeof(parameters) = 'object'),
    approved_at timestamptz NOT NULL DEFAULT now(),
    approved_by uuid, -- persistent access sessions will be introduced in a later migration
    override_reason text,
    UNIQUE (category_id,revision_number),
    UNIQUE (id,category_id),
    UNIQUE (id,discipline_id),
    FOREIGN KEY (category_id,discipline_id) REFERENCES categories(id,discipline_id)
);
CREATE TABLE category_revision_members (
    revision_id uuid NOT NULL,
    discipline_id uuid NOT NULL,
    entry_id uuid NOT NULL,
    original_rule_id uuid,
    assignment_type assignment_type NOT NULL,
    override_reason text,
    PRIMARY KEY (revision_id,entry_id),
    FOREIGN KEY (revision_id,discipline_id) REFERENCES category_revisions(id,discipline_id),
    FOREIGN KEY (entry_id,discipline_id) REFERENCES entries(id,discipline_id),
    FOREIGN KEY (original_rule_id,discipline_id) REFERENCES category_rules(id,discipline_id)
);
ALTER TABLE categories ADD CONSTRAINT categories_approved_revision_fk
    FOREIGN KEY (approved_revision_id,id) REFERENCES category_revisions(id,category_id);
-- Approval is invalidated even if the existing registry API changes a member.
CREATE FUNCTION invalidate_category_membership() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        UPDATE categories SET approved_revision_id=NULL, updated_at=now() WHERE id=OLD.category_id;
    END IF;
    IF TG_OP <> 'DELETE' THEN
        UPDATE categories SET approved_revision_id=NULL, updated_at=now() WHERE id=NEW.category_id;
    END IF;
    RETURN NULL;
END;
$$;
CREATE TRIGGER category_members_changed AFTER INSERT OR UPDATE OR DELETE ON category_members
    FOR EACH ROW EXECUTE FUNCTION invalidate_category_membership();
CREATE FUNCTION invalidate_category_athlete() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF ROW(OLD.birth_date,OLD.sex,OLD.technical_rank,OLD.status,OLD.medical_status) IS DISTINCT FROM
       ROW(NEW.birth_date,NEW.sex,NEW.technical_rank,NEW.status,NEW.medical_status) THEN
        UPDATE categories SET approved_revision_id=NULL, updated_at=now()
        WHERE id IN (SELECT cm.category_id FROM category_members cm JOIN entries e ON e.id=cm.entry_id WHERE e.athlete_id=NEW.id);
    ELSIF COALESCE(OLD.measured_weight,OLD.declared_weight) IS DISTINCT FROM COALESCE(NEW.measured_weight,NEW.declared_weight) THEN
        UPDATE categories SET approved_revision_id=NULL, updated_at=now()
        WHERE id IN (SELECT cm.category_id FROM category_members cm JOIN entries e ON e.id=cm.entry_id JOIN disciplines d ON d.id=e.discipline_id WHERE e.athlete_id=NEW.id AND d.code='SPARRING');
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER athlete_category_invalidation AFTER UPDATE ON athletes FOR EACH ROW EXECUTE FUNCTION invalidate_category_athlete();
CREATE FUNCTION invalidate_category_entry() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.status IS DISTINCT FROM NEW.status THEN
        UPDATE categories SET approved_revision_id=NULL, updated_at=now()
        WHERE id=(SELECT category_id FROM category_members WHERE entry_id=NEW.id);
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER entry_category_invalidation AFTER UPDATE ON entries FOR EACH ROW EXECUTE FUNCTION invalidate_category_entry();
