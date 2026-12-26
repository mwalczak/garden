-- What a photo shows and the work it belongs to are told apart: a photo of work can show a plant too, and is then also
-- among those of the plant. A photo of neither shows the garden in general. Only labels stand alone.
ALTER TABLE photos
    DROP CONSTRAINT photos_subject_check,
    ADD CONSTRAINT photos_subject_check CHECK (product_id IS NULL OR num_nonnulls(species_id, task_id) = 0),
    ADD CONSTRAINT photos_plant_has_species CHECK (species_id IS NOT NULL OR num_nonnulls(plant_id, occurrence_id, check_id) = 0);
