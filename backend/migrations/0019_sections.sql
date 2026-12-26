-- A numbered part of the garden, such as "1. Warzywnik": any square metres of its areas, whatever covers them. What stands on them
-- is worked out from where it is.
CREATE TABLE sections (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    number       integer NOT NULL CHECK (number BETWEEN 1 AND 999),
    name         text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id),
    UNIQUE (garden_id, number)
);

-- A square metre is in one section at most.
CREATE TABLE section_cells (
    area_id      uuid NOT NULL,
    "row"        integer NOT NULL,
    col          integer NOT NULL,
    garden_id    uuid NOT NULL,
    section_id   uuid NOT NULL,
    PRIMARY KEY (area_id, "row", col),
    FOREIGN KEY (garden_id, area_id) REFERENCES areas (garden_id, id) ON DELETE CASCADE,
    FOREIGN KEY (garden_id, section_id) REFERENCES sections (garden_id, id) ON DELETE CASCADE
);
CREATE INDEX section_cells_section_id ON section_cells (garden_id, section_id);

-- Where a photo was taken, said by the user. It outlives its section.
ALTER TABLE photos
    ADD COLUMN section_id uuid,
    ADD CONSTRAINT photos_label_has_no_section CHECK (num_nonnulls(product_id, section_id) <= 1),
    ADD FOREIGN KEY (garden_id, section_id) REFERENCES sections (garden_id, id) ON DELETE SET NULL (section_id);
CREATE INDEX photos_section_id ON photos (garden_id, section_id);
