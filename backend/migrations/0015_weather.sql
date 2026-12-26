-- What the weather was, by place and day, as fetched from Open-Meteo. Shared by all gardens nearby: places are rounded to
-- 0.01 of a degree, about 1 km. A value is null when the service has none for that day, which is not the same as 0.
CREATE TABLE weather (
    latitude       numeric(4, 2) NOT NULL,
    longitude      numeric(5, 2) NOT NULL,
    day            date NOT NULL,
    -- °C, 2 m above the ground.
    temp_min       real,
    temp_max       real,
    -- Rain and melted snow, mm.
    precipitation  real,
    -- The deepest of the day, cm.
    snow_depth     real,
    fetched_at     timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (latitude, longitude, day)
);
