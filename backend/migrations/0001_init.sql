CREATE TABLE users (
    id          uuid PRIMARY KEY,
    email       text NOT NULL,
    name        text,
    -- Google's stable account id; null until the first sign-in (e.g. for a user made by the seed).
    google_sub  text UNIQUE,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX users_email_key ON users (lower(email));

-- Only the SHA-256 of a session token is stored.
CREATE TABLE sessions (
    id           uuid PRIMARY KEY,
    user_id      uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    hash         bytea NOT NULL UNIQUE,
    created_at   timestamptz NOT NULL DEFAULT now(),
    expires_at   timestamptz NOT NULL
);
CREATE INDEX sessions_user_id ON sessions (user_id);

-- A garden is the tenant: everything below belongs to exactly one, and the composite foreign keys keep a record
-- from pointing at another garden's area, species or plant.
CREATE TABLE gardens (
    id          uuid PRIMARY KEY,
    owner_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name        text NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX gardens_owner_id ON gardens (owner_id);

-- A rectangle of ground with its own plan, e.g. the front yard. Sizes are in metres.
CREATE TABLE areas (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name        text NOT NULL,
    width       integer NOT NULL CHECK (width BETWEEN 1 AND 200),
    height      integer NOT NULL CHECK (height BETWEEN 1 AND 200),
    position    integer NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id)
);

-- What covers each square metre; no row means nothing is marked.
CREATE TABLE area_zones (
    area_id     uuid NOT NULL REFERENCES areas (id) ON DELETE CASCADE,
    "row"       integer NOT NULL CHECK ("row" >= 0),
    col         integer NOT NULL CHECK (col >= 0),
    zone        text NOT NULL,
    PRIMARY KEY (area_id, "row", col)
);

-- The garden's own list of plants to choose from; each garden starts with a copy of the default one.
CREATE TABLE species (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name        text NOT NULL,
    emoji       text NOT NULL,
    kind        text NOT NULL,
    notes       text,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id)
);
CREATE UNIQUE INDEX species_name_key ON species (garden_id, lower(name));

-- A plant on the plan: a circle of diameter `spread` centred at (x, y), in metres from the area's top left corner.
CREATE TABLE plants (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    area_id     uuid NOT NULL,
    species_id  uuid NOT NULL,
    x           double precision NOT NULL CHECK (x >= 0),
    y           double precision NOT NULL CHECK (y >= 0),
    spread      double precision NOT NULL DEFAULT 1 CHECK (spread BETWEEN 0.1 AND 30),
    planted_on  date,
    notes       text,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id),
    FOREIGN KEY (garden_id, area_id) REFERENCES areas (garden_id, id) ON DELETE CASCADE,
    FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id)
);
CREATE INDEX plants_area_id ON plants (garden_id, area_id);
CREATE INDEX plants_species_id ON plants (garden_id, species_id);
CREATE INDEX plants_planted_on ON plants (garden_id, planted_on);

-- Work in the garden: planned (`due_on`), done (`done_on`), optionally repeating. It can concern an area, every
-- plant of a species, or one plant.
CREATE TABLE tasks (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    area_id      uuid,
    species_id   uuid,
    plant_id     uuid,
    kind         text NOT NULL,
    notes        text,
    due_on       date NOT NULL,
    done_on      date,
    -- Completing the task plans the next one this many days after it was done.
    repeat_days  integer CHECK (repeat_days BETWEEN 1 AND 3650),
    -- The completed task this one was planned from, so reopening that one can take this back.
    previous_id  uuid REFERENCES tasks (id) ON DELETE SET NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (garden_id, area_id) REFERENCES areas (garden_id, id) ON DELETE SET NULL (area_id),
    FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id) ON DELETE SET NULL (species_id),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE SET NULL (plant_id)
);
CREATE INDEX tasks_calendar ON tasks (garden_id, (COALESCE(done_on, due_on)));
CREATE INDEX tasks_plant_id ON tasks (garden_id, plant_id);
CREATE INDEX tasks_previous_id ON tasks (previous_id);

-- Starting data already loaded, so a garden the owner changed or deleted is never loaded again.
CREATE TABLE seeds (
    name        text PRIMARY KEY,
    applied_at  timestamptz NOT NULL DEFAULT now()
);
