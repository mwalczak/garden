-- What the user wants to remember in the calendar: a name, a day and photos. It is never something to do.
CREATE TABLE events (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name         text NOT NULL,
    day          date NOT NULL,
    notes        text,
    species_id   uuid,
    plant_id     uuid,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id),
    FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id) ON DELETE SET NULL (species_id),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE SET NULL (plant_id)
);
CREATE INDEX events_day ON events (garden_id, day);
CREATE INDEX events_plant_id ON events (garden_id, plant_id);

-- A photo is in one entry of the calendar at most. It outlives its event.
ALTER TABLE photos
    ADD COLUMN event_id uuid,
    ADD CONSTRAINT photos_one_entry CHECK (num_nonnulls(product_id, task_id, event_id) <= 1),
    ADD FOREIGN KEY (garden_id, event_id) REFERENCES events (garden_id, id) ON DELETE SET NULL (event_id);
CREATE INDEX photos_event_id ON photos (garden_id, event_id);
