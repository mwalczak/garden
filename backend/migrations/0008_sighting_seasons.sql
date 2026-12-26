-- An animal can also be seen in some seasons of every year ("Wróbel – cały rok"), instead of on given days.
ALTER TABLE sightings
    ADD COLUMN seasons text[] NOT NULL DEFAULT '{}' CHECK (seasons <@ '{spring,summer,autumn,winter}'),
    ADD CONSTRAINT sightings_seasons_or_days CHECK (seasons = '{}' OR seen_from IS NULL);
