-- Pests and diseases of the garden's plants, and what was done about them.

-- The user's own plant protection products. One that is used up stays, so the history can still name it.
CREATE TABLE products (
    id                uuid PRIMARY KEY,
    garden_id         uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name              text NOT NULL,
    active_substance  text,
    -- What it is for, e.g. "mszyce na różach".
    purpose           text,
    amount            double precision CHECK (amount >= 0),
    unit              text,
    expires_on        date,
    used_up_on        date,
    notes             text,
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id)
);

-- The garden's list of pests and diseases to choose from.
CREATE TABLE problems (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name        text NOT NULL,
    kind        text NOT NULL,
    notes       text,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id)
);
CREATE UNIQUE INDEX problems_name_key ON problems (garden_id, lower(name));

-- A problem seen on one plant from a given day. When the plant is taken off the plan, it stays with the species.
CREATE TABLE occurrences (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    species_id  uuid NOT NULL,
    plant_id    uuid,
    problem_id  uuid,
    diagnosis   text NOT NULL,
    noticed_on  date NOT NULL,
    symptoms    text,
    severity    text,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id),
    CONSTRAINT occurrences_diagnosis_check CHECK ((diagnosis = 'undetermined') = (problem_id IS NULL)),
    CONSTRAINT occurrences_species_fkey FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE SET NULL (plant_id),
    FOREIGN KEY (garden_id, problem_id) REFERENCES problems (garden_id, id)
);
CREATE INDEX occurrences_noticed_on ON occurrences (garden_id, noticed_on);
CREATE INDEX occurrences_plant_id ON occurrences (garden_id, plant_id);
CREATE INDEX occurrences_species_id ON occurrences (garden_id, species_id);
CREATE INDEX occurrences_problem_id ON occurrences (garden_id, problem_id);

-- What was really done about it, by hand or with a product.
CREATE TABLE treatments (
    id             uuid PRIMARY KEY,
    garden_id      uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    occurrence_id  uuid NOT NULL,
    done_on        date NOT NULL,
    method         text,
    product_id     uuid,
    dose           text,
    notes          text,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT treatments_how_check CHECK (method IS NOT NULL OR product_id IS NOT NULL),
    FOREIGN KEY (garden_id, occurrence_id) REFERENCES occurrences (garden_id, id) ON DELETE CASCADE,
    FOREIGN KEY (garden_id, product_id) REFERENCES products (garden_id, id)
);
CREATE INDEX treatments_occurrence_id ON treatments (garden_id, occurrence_id);
CREATE INDEX treatments_product_id ON treatments (garden_id, product_id);

-- A look at a plant: how an occurrence is going, or (without one) whether a problem of past years is back.
CREATE TABLE checks (
    id             uuid PRIMARY KEY,
    garden_id      uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    occurrence_id  uuid,
    species_id     uuid,
    plant_id       uuid,
    problem_id     uuid,
    checked_on     date NOT NULL,
    result         text NOT NULL,
    severity       text,
    notes          text,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id),
    CONSTRAINT checks_subject_check CHECK (
        CASE WHEN occurrence_id IS NULL THEN species_id IS NOT NULL AND problem_id IS NOT NULL
             ELSE species_id IS NULL AND plant_id IS NULL AND problem_id IS NULL END),
    CONSTRAINT checks_result_check CHECK ((occurrence_id IS NULL) = (result IN ('no_symptoms', 'symptoms'))),
    FOREIGN KEY (garden_id, occurrence_id) REFERENCES occurrences (garden_id, id) ON DELETE CASCADE,
    CONSTRAINT checks_species_fkey FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE SET NULL (plant_id),
    FOREIGN KEY (garden_id, problem_id) REFERENCES problems (garden_id, id)
);
CREATE INDEX checks_occurrence_id ON checks (garden_id, occurrence_id);
CREATE INDEX checks_plant_id ON checks (garden_id, plant_id);
CREATE INDEX checks_species_id ON checks (garden_id, species_id);
CREATE INDEX checks_problem_id ON checks (garden_id, problem_id);

-- A reminder to look at a plant: about an occurrence, or about a problem that may come back.
ALTER TABLE tasks
    ADD COLUMN occurrence_id uuid,
    ADD COLUMN problem_id uuid,
    ADD FOREIGN KEY (garden_id, occurrence_id) REFERENCES occurrences (garden_id, id) ON DELETE SET NULL (occurrence_id),
    ADD FOREIGN KEY (garden_id, problem_id) REFERENCES problems (garden_id, id) ON DELETE SET NULL (problem_id);
CREATE INDEX tasks_occurrence_id ON tasks (garden_id, occurrence_id);
CREATE INDEX tasks_problem_id ON tasks (garden_id, problem_id);

-- What the user decided about an earlier check proposed for a season, so that it is proposed once.
CREATE TABLE forecast_decisions (
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    plant_id    uuid NOT NULL,
    problem_id  uuid NOT NULL,
    -- The year the problem is expected in.
    season      integer NOT NULL,
    accepted    boolean NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (garden_id, plant_id, problem_id, season),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE CASCADE,
    FOREIGN KEY (garden_id, problem_id) REFERENCES problems (garden_id, id) ON DELETE CASCADE
);

-- A photo can also show an occurrence, a check of it, or the label of a product, which has no species.
ALTER TABLE photos
    ALTER COLUMN species_id DROP NOT NULL,
    ADD COLUMN occurrence_id uuid,
    ADD COLUMN check_id uuid,
    ADD COLUMN product_id uuid,
    ADD CONSTRAINT photos_subject_check CHECK ((product_id IS NULL) = (species_id IS NOT NULL)),
    ADD FOREIGN KEY (garden_id, occurrence_id) REFERENCES occurrences (garden_id, id) ON DELETE SET NULL (occurrence_id),
    ADD FOREIGN KEY (garden_id, check_id) REFERENCES checks (garden_id, id) ON DELETE SET NULL (check_id),
    ADD FOREIGN KEY (garden_id, product_id) REFERENCES products (garden_id, id) ON DELETE CASCADE;
CREATE INDEX photos_occurrence_id ON photos (garden_id, occurrence_id);
CREATE INDEX photos_check_id ON photos (garden_id, check_id);
CREATE INDEX photos_product_id ON photos (garden_id, product_id);
