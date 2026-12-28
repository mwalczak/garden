-- Photos of the garden that show a tool too. They stay in the gallery with all they had; a photo in `photos.equipment_id` shows
-- only the tool. `photo_id` isn't a foreign key, so that a photo back from the trash shows it again.
CREATE TABLE equipment_pictures (
    garden_id       uuid NOT NULL,
    equipment_id    uuid NOT NULL,
    photo_id        uuid NOT NULL,
    PRIMARY KEY (garden_id, equipment_id, photo_id),
    FOREIGN KEY (garden_id, equipment_id) REFERENCES equipment (garden_id, id) ON DELETE CASCADE
);
