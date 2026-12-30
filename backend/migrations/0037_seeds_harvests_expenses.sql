-- Packets of seeds the user has (`routes/seeds.rs`). Keeping them plants nothing.
CREATE TABLE seed_packets (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    species_id   uuid NOT NULL,
    variety      text,
    stock        text NOT NULL,
    own          boolean NOT NULL,
    expires_on   date,
    notes        text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id),
    CONSTRAINT seed_packets_species_fkey FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id)
);
CREATE INDEX seed_packets_species_id ON seed_packets (garden_id, species_id);

-- What was picked and how it tasted (`routes/harvests.rs`). The variety and the section stay when the plant is gone.
CREATE TABLE harvests (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    species_id   uuid NOT NULL,
    plant_id     uuid,
    section_id   uuid,
    variety      text,
    harvested_on date NOT NULL,
    taste        integer CHECK (taste BETWEEN 1 AND 5),
    crop_size    text,
    grow_again   text,
    weight_kg    double precision CHECK (weight_kg >= 0),
    pieces       integer CHECK (pieces >= 0),
    notes        text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id),
    CONSTRAINT harvests_species_fkey FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE SET NULL (plant_id),
    FOREIGN KEY (garden_id, section_id) REFERENCES sections (garden_id, id) ON DELETE SET NULL (section_id)
);
CREATE INDEX harvests_species_id ON harvests (garden_id, species_id);
CREATE INDEX harvests_plant_id ON harvests (garden_id, plant_id);

-- Small purchases (`routes/expenses.rs`). What a tool cost is kept with the tool.
CREATE TABLE expenses (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name         text NOT NULL,
    spent_on     date NOT NULL,
    amount       double precision NOT NULL CHECK (amount >= 0),
    category     text NOT NULL,
    species_id   uuid,
    plant_id     uuid,
    equipment_id uuid,
    notes        text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id),
    FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id) ON DELETE SET NULL (species_id),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE SET NULL (plant_id),
    FOREIGN KEY (garden_id, equipment_id) REFERENCES equipment (garden_id, id) ON DELETE SET NULL (equipment_id)
);
CREATE INDEX expenses_spent_on ON expenses (garden_id, spent_on);
CREATE INDEX expenses_plant_id ON expenses (garden_id, plant_id);

-- A photo of a packet or of a receipt shows nothing else, like that of a tool. One of a harvest stays among the garden's photos,
-- also when it is in work or in an event, and outlives the harvest.
ALTER TABLE photos
    ADD seed_id uuid,
    ADD expense_id uuid,
    ADD harvest_id uuid,
    ADD FOREIGN KEY (garden_id, seed_id) REFERENCES seed_packets (garden_id, id) ON DELETE CASCADE,
    ADD FOREIGN KEY (garden_id, expense_id) REFERENCES expenses (garden_id, id) ON DELETE CASCADE,
    ADD FOREIGN KEY (garden_id, harvest_id) REFERENCES harvests (garden_id, id) ON DELETE SET NULL (harvest_id),
    ADD CONSTRAINT photos_of_things CHECK (num_nonnulls(product_id, equipment_id, seed_id, expense_id) = 0
        OR num_nonnulls(product_id, equipment_id, seed_id, expense_id) = 1 AND num_nonnulls(species_id, plant_id, occurrence_id,
            check_id, task_id, event_id, section_id, harvest_id) = 0);
CREATE INDEX photos_seed_id ON photos (garden_id, seed_id);
CREATE INDEX photos_expense_id ON photos (garden_id, expense_id);
CREATE INDEX photos_harvest_id ON photos (garden_id, harvest_id);

-- Grown on purpose at the same time as another crop of the bed.
ALTER TABLE crops ADD companion boolean NOT NULL DEFAULT false;
