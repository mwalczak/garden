-- Photos of plants, to see how they grow over the years. The files are in PHOTOS_DIR, as `<garden_id>/<id>.jpg`.
-- A photo always belongs to a species, so when its plant is taken off the plan (an annual, say) the photo stays.
CREATE TABLE photos (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    species_id  uuid NOT NULL,
    -- Null: the photo shows the species in general, e.g. a whole row of carrots.
    plant_id    uuid,
    taken_on    date NOT NULL,
    notes       text,
    -- In pixels.
    width       integer NOT NULL,
    height      integer NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT photos_species_fkey FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id),
    FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE SET NULL (plant_id)
);
CREATE INDEX photos_taken_on ON photos (garden_id, taken_on);
CREATE INDEX photos_species_id ON photos (garden_id, species_id);
CREATE INDEX photos_plant_id ON photos (garden_id, plant_id);
