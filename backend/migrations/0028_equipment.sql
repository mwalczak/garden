-- Tools and machines of the garden, what was done with them, and their papers (`routes/equipment.rs`).
CREATE TABLE equipment (
    id              uuid PRIMARY KEY,
    garden_id       uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name            text NOT NULL,
    category        text NOT NULL,
    status          text NOT NULL,
    manufacturer    text,
    model           text,
    bought_on       date,
    price           double precision CHECK (price >= 0),
    warranty_until  date,
    kept_in         text,
    notes           text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id)
);

CREATE TABLE equipment_entries (
    id              uuid PRIMARY KEY,
    garden_id       uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    equipment_id    uuid NOT NULL,
    kind            text NOT NULL,
    done_on         date NOT NULL,
    description     text NOT NULL,
    cost            double precision CHECK (cost >= 0),
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (garden_id, equipment_id) REFERENCES equipment (garden_id, id) ON DELETE CASCADE
);
CREATE INDEX equipment_entries_equipment_id ON equipment_entries (garden_id, equipment_id);

-- The files are next to those of the photos.
CREATE TABLE equipment_documents (
    id              uuid PRIMARY KEY,
    garden_id       uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    equipment_id    uuid NOT NULL,
    kind            text NOT NULL,
    name            text NOT NULL,
    -- A PDF; otherwise a JPEG, kept like a photo.
    pdf             boolean NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (garden_id, equipment_id) REFERENCES equipment (garden_id, id) ON DELETE CASCADE
);
CREATE INDEX equipment_documents_equipment_id ON equipment_documents (garden_id, equipment_id);

-- A photo of a tool shows nothing else.
ALTER TABLE photos
    ADD equipment_id uuid,
    ADD FOREIGN KEY (garden_id, equipment_id) REFERENCES equipment (garden_id, id) ON DELETE CASCADE,
    ADD CONSTRAINT photos_of_equipment CHECK (equipment_id IS NULL OR num_nonnulls(species_id, plant_id, occurrence_id,
        check_id, product_id, task_id, event_id, section_id) = 0);
CREATE INDEX photos_equipment_id ON photos (garden_id, equipment_id);

-- What the work was done with, or the tool to be serviced.
ALTER TABLE tasks
    ADD cost double precision CHECK (cost >= 0),
    ADD equipment_id uuid,
    ADD FOREIGN KEY (garden_id, equipment_id) REFERENCES equipment (garden_id, id) ON DELETE SET NULL (equipment_id);
CREATE INDEX tasks_equipment_id ON tasks (garden_id, equipment_id);
