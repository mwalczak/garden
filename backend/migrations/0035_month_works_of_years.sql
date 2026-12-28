-- How many plants one mark stands for, e.g. a clump of 7; null when nobody said. It isn't added to what was said about a section.
ALTER TABLE plants ADD plant_count integer CHECK (plant_count BETWEEN 1 AND 10000);

-- Each work of a month on its own, with the years it is for, so that one year can be left out without losing the others.
CREATE TABLE monthly_works (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    month       integer NOT NULL CHECK (month BETWEEN 1 AND 12),
    work        text NOT NULL,
    from_year   integer NOT NULL,
    -- The last one; the same as the first for a work done once, null when it comes back every year.
    until_year  integer CHECK (until_year >= from_year),
    -- Years left out in between.
    skipped     integer[] NOT NULL DEFAULT '{}',
    -- Years it was ticked off in.
    done        integer[] NOT NULL DEFAULT '{}',
    -- In the order shown.
    position    integer NOT NULL
);
CREATE INDEX ON monthly_works (garden_id, month, position);

-- Until now a work was for every year, also those before it was written. It begins with the first such month after it was last
-- saved, or with the first year it was ticked off in.
INSERT INTO monthly_works (id, garden_id, month, work, from_year, done, position)
SELECT gen_random_uuid(), m.garden_id, m.month, w.work,
       LEAST(extract(year FROM m.updated_at)::int + CASE WHEN m.month < extract(month FROM m.updated_at) THEN 1 ELSE 0 END, d.years[1]),
       COALESCE(d.years, '{}'), w.place
FROM month_works m
CROSS JOIN unnest(m.works) WITH ORDINALITY AS w (work, place)
CROSS JOIN LATERAL (
    SELECT array_agg(year ORDER BY year) AS years FROM month_works_done
    WHERE garden_id = m.garden_id AND month = m.month AND work = w.work
) d;

DROP TABLE month_works_done;
DROP TABLE month_works;
