-- Dates of every year the calendar reminds of, such as the "ice saints" of May. Each garden has its own list, which starts
-- with the default one (`routes/yearly_dates.rs`).
CREATE TABLE yearly_dates (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    month        integer NOT NULL,
    day          integer NOT NULL,
    name         text NOT NULL,
    icon         text NOT NULL,
    notes        text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    -- 2024 has a 29 February.
    CONSTRAINT yearly_dates_exist CHECK (make_date(2024, month, day) IS NOT NULL)
);
CREATE INDEX yearly_dates_garden_id ON yearly_dates (garden_id, month, day);

-- The apps had these built in until now.
INSERT INTO yearly_dates (id, garden_id, month, day, name, icon, notes)
SELECT gen_random_uuid(), g.id, 5, d.day, d.name, '❄️', d.notes
FROM gardens g CROSS JOIN (VALUES
    (12, 'Pankracy', 'Zimny ogrodnik. Według tradycji w tych dniach wracają przymrozki, więc wrażliwe rośliny lepiej osłonić.'),
    (13, 'Serwacy', 'Zimny ogrodnik. Według tradycji w tych dniach wracają przymrozki, więc wrażliwe rośliny lepiej osłonić.'),
    (14, 'Bonifacy', 'Zimny ogrodnik. Według tradycji w tych dniach wracają przymrozki, więc wrażliwe rośliny lepiej osłonić.'),
    (15, 'Zimna Zośka', 'Dzień po zimnych ogrodnikach. Według tradycji po nim mijają wiosenne przymrozki.')
) AS d (day, name, notes);

-- For how many years before a crop the same species in the bed is pointed out; 0 turns it off.
ALTER TABLE gardens ADD COLUMN crop_rest_years integer NOT NULL DEFAULT 3 CHECK (crop_rest_years BETWEEN 0 AND 10);
