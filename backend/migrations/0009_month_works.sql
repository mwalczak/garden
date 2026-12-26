-- Short notes on what to do in a month of every year, shown under its name in the calendar. They have no day and are
-- never overdue; the weather and the plants decide.
CREATE TABLE month_works (
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    month        int4 NOT NULL CHECK (month BETWEEN 1 AND 12),
    -- In the order shown; a month without any has no row.
    works        text[] NOT NULL,
    updated_at   timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (garden_id, month)
);
