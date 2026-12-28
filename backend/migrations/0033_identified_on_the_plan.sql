-- The number of a plant that somebody marked as not recognised, counted in its garden. It never changes and isn't used
-- again, so that it tells the same plant on a list and on the plan, also once it is recognised.
-- `variety` is that of one plant, e.g. 'Szampion' of an apple tree.
ALTER TABLE gardens ADD COLUMN numbered_plants integer NOT NULL DEFAULT 0;
ALTER TABLE plants ADD COLUMN identify_number integer, ADD COLUMN variety text;

-- Those that wait already are numbered as they stand on the plan, from its top.
UPDATE plants p SET identify_number = n.number
FROM (
    SELECT p.id, row_number() OVER (PARTITION BY p.garden_id ORDER BY a.position, a.id, floor(p.y), p.x, p.id) AS number
    FROM plants p JOIN areas a ON a.id = p.area_id WHERE p.to_identify
) n
WHERE p.id = n.id;
UPDATE gardens g SET numbered_plants = (SELECT count(*) FROM plants p WHERE p.garden_id = g.id AND p.to_identify);

CREATE FUNCTION number_plant_to_identify() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE gardens SET numbered_plants = numbered_plants + 1 WHERE id = NEW.garden_id RETURNING numbered_plants INTO NEW.identify_number;
    RETURN NEW;
END $$;
CREATE TRIGGER number_plant_to_identify BEFORE INSERT OR UPDATE ON plants
    FOR EACH ROW WHEN (NEW.to_identify AND NEW.identify_number IS NULL) EXECUTE FUNCTION number_plant_to_identify();
