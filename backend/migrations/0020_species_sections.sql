-- The sections a species grows in, said by the user, whether or not its plants have a place on the plan there.
CREATE TABLE species_sections (
    garden_id    uuid NOT NULL,
    species_id   uuid NOT NULL,
    section_id   uuid NOT NULL,
    PRIMARY KEY (species_id, section_id),
    FOREIGN KEY (garden_id, species_id) REFERENCES species (garden_id, id) ON DELETE CASCADE,
    FOREIGN KEY (garden_id, section_id) REFERENCES sections (garden_id, id) ON DELETE CASCADE
);
CREATE INDEX species_sections_section_id ON species_sections (garden_id, section_id);
