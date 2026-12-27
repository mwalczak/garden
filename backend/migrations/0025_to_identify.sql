-- A plant nobody has recognised yet. It keeps its temporary name once recognised, as a part of its history.
ALTER TABLE plants
    ADD COLUMN to_identify boolean NOT NULL DEFAULT false,
    ADD COLUMN temporary_name text;
