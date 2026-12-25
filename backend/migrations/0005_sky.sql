-- Where the garden is, for sunrise, sunset and the like. Null until someone picks a place.
ALTER TABLE gardens
    ADD COLUMN place      text,
    ADD COLUMN latitude   double precision CHECK (latitude BETWEEN -90 AND 90),
    ADD COLUMN longitude  double precision CHECK (longitude BETWEEN -180 AND 180),
    -- As in the IANA database, e.g. Europe/Warsaw.
    ADD COLUMN time_zone  text,
    -- The moon's phases on whose days the garden rests: no sowing or planting.
    ADD COLUMN rest_phases text[] NOT NULL DEFAULT '{new_moon,full_moon}',
    ADD CONSTRAINT gardens_whole_location CHECK (num_nulls(place, latitude, longitude, time_zone) IN (0, 4));
