-- A problem can concern a whole section instead of one plant. When the section is deleted, it stays in the history.
-- The day it was noticed may not be known: then only the year, with or without the month, or nothing.
ALTER TABLE occurrences
    ALTER species_id DROP NOT NULL,
    ALTER noticed_on DROP NOT NULL,
    ADD noticed_year integer CHECK (noticed_year BETWEEN 1900 AND 2200),
    ADD noticed_month integer CHECK (noticed_month BETWEEN 1 AND 12),
    ADD section_id uuid,
    ADD status text NOT NULL DEFAULT 'active',
    ADD CONSTRAINT occurrences_noticed_check CHECK (noticed_on IS NULL OR num_nonnulls(noticed_year, noticed_month) = 0),
    ADD CONSTRAINT occurrences_month_has_year CHECK (noticed_month IS NULL OR noticed_year IS NOT NULL),
    ADD CONSTRAINT occurrences_subject_check CHECK (section_id IS NULL OR num_nonnulls(species_id, plant_id) = 0),
    ADD FOREIGN KEY (garden_id, section_id) REFERENCES sections (garden_id, id) ON DELETE SET NULL (section_id);
CREATE INDEX occurrences_section_id ON occurrences (garden_id, section_id);

-- Those whose last check said so are over.
UPDATE occurrences o SET status = 'resolved'
WHERE (SELECT result FROM checks c WHERE c.occurrence_id = o.id ORDER BY checked_on DESC, created_at DESC, id DESC LIMIT 1) = 'resolved';

-- A product can also be used without any problem, such as a fertilizer: on a plant, a species, a section or the whole
-- garden. And the user can say whether it helped.
ALTER TABLE treatments
    ALTER occurrence_id DROP NOT NULL,
    ADD effect text,
    ADD species_id uuid,
    ADD plant_id uuid,
    ADD section_id uuid,
    ADD CONSTRAINT treatments_subject_check CHECK (
        CASE WHEN occurrence_id IS NULL THEN product_id IS NOT NULL AND (section_id IS NULL OR num_nonnulls(species_id, plant_id) = 0)
             ELSE num_nonnulls(species_id, plant_id, section_id) = 0 END),
    ADD FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id) ON DELETE SET NULL (species_id),
    ADD FOREIGN KEY (garden_id, plant_id) REFERENCES plants (garden_id, id) ON DELETE SET NULL (plant_id),
    ADD FOREIGN KEY (garden_id, section_id) REFERENCES sections (garden_id, id) ON DELETE SET NULL (section_id);
CREATE INDEX treatments_plant_id ON treatments (garden_id, plant_id);

-- A photo of a problem of a section shows no species.
ALTER TABLE photos
    DROP CONSTRAINT photos_plant_has_species,
    ADD CONSTRAINT photos_plant_has_species CHECK (species_id IS NOT NULL OR plant_id IS NULL);
