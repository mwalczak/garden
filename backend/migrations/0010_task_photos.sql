-- A photo can also belong to work in the calendar. Like a label, it then has no species and is not among those of plants.
ALTER TABLE tasks ADD UNIQUE (garden_id, id);
ALTER TABLE photos
    ADD COLUMN task_id uuid,
    DROP CONSTRAINT photos_subject_check,
    ADD CONSTRAINT photos_subject_check CHECK (num_nonnulls(species_id, product_id, task_id) = 1),
    ADD FOREIGN KEY (garden_id, task_id) REFERENCES tasks (garden_id, id) ON DELETE CASCADE;
CREATE INDEX photos_task_id ON photos (garden_id, task_id);
