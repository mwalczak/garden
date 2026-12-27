-- Water and power on the plan (`routes/utilities.rs`): a layer over the plants and the ground, which changes neither.

-- A drip circuit, numbered on its own, apart from the sections of the garden.
CREATE TABLE water_circuits (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    number       integer NOT NULL CHECK (number BETWEEN 1 AND 999),
    name         text,
    notes        text,
    UNIQUE (garden_id, id),
    -- Two can swap their numbers in one save.
    UNIQUE (garden_id, number) DEFERRABLE INITIALLY DEFERRED
);

-- A tap, a tank, a sprinkler or a power socket. One that is already on the plan as a plant's mark is where the mark is.
CREATE TABLE utility_points (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    kind         text NOT NULL,
    name         text,
    notes        text,
    plant_id     uuid,
    area_id      uuid,
    x            double precision,
    y            double precision,
    radius       double precision,
    CHECK (num_nonnulls(area_id, x, y) = CASE WHEN plant_id IS NULL THEN 3 ELSE 0 END),
    UNIQUE (garden_id, plant_id),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE CASCADE,
    FOREIGN KEY (garden_id, area_id) REFERENCES areas (garden_id, id) ON DELETE CASCADE
);
CREATE INDEX utility_points_area_id ON utility_points (garden_id, area_id);

-- Where a drip line runs, or the outline of what is more or less watered. `points` are `{x, y}` in metres.
CREATE TABLE water_lines (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    area_id      uuid NOT NULL,
    circuit_id   uuid,
    kind         text NOT NULL,
    points       jsonb NOT NULL,
    FOREIGN KEY (garden_id, area_id) REFERENCES areas (garden_id, id) ON DELETE CASCADE,
    FOREIGN KEY (garden_id, circuit_id) REFERENCES water_circuits (garden_id, id) ON DELETE SET NULL (circuit_id)
);
CREATE INDEX water_lines_area_id ON water_lines (garden_id, area_id);
CREATE INDEX water_lines_circuit_id ON water_lines (garden_id, circuit_id);
