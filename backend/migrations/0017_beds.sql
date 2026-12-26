-- A place where crops change from year to year: a raised bed, a patch or a part of the greenhouse. It has a rectangle on its
-- area once it is marked there, in metres from the top left corner.
CREATE TABLE beds (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    area_id      uuid NOT NULL,
    name         text NOT NULL,
    x            double precision,
    y            double precision,
    width        double precision,
    height       double precision,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    CHECK (num_nonnulls(x, y, width, height) IN (0, 4)),
    UNIQUE (garden_id, id),
    FOREIGN KEY (garden_id, area_id) REFERENCES areas (garden_id, id) ON DELETE CASCADE
);
CREATE INDEX beds_area_id ON beds (garden_id, area_id);

-- What grew in a bed in the season of `year`, or is planned there. Many can grow at once, and the days may be unknown.
CREATE TABLE crops (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    bed_id       uuid NOT NULL,
    species_id   uuid NOT NULL,
    year         integer NOT NULL CHECK (year BETWEEN 1900 AND 2200),
    stage        text NOT NULL,
    grown_from   date,
    grown_to     date,
    notes        text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    CHECK (grown_from <= grown_to),
    UNIQUE (garden_id, id),
    FOREIGN KEY (garden_id, bed_id) REFERENCES beds (garden_id, id) ON DELETE CASCADE,
    CONSTRAINT crops_species_fkey FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id)
);
CREATE INDEX crops_bed_id ON crops (garden_id, bed_id);
CREATE INDEX crops_species_id ON crops (garden_id, species_id);

-- The work and the events of the calendar a crop is linked with.
CREATE TABLE crop_tasks (
    crop_id      uuid NOT NULL REFERENCES crops (id) ON DELETE CASCADE,
    task_id      uuid NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
    PRIMARY KEY (crop_id, task_id)
);
CREATE INDEX crop_tasks_task_id ON crop_tasks (task_id);
CREATE TABLE crop_events (
    crop_id      uuid NOT NULL REFERENCES crops (id) ON DELETE CASCADE,
    event_id     uuid NOT NULL REFERENCES events (id) ON DELETE CASCADE,
    PRIMARY KEY (crop_id, event_id)
);
CREATE INDEX crop_events_event_id ON crop_events (event_id);
