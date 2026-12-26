-- The works of a month are the same every year, but each year they are ticked off anew. Kept by the text of the work, so it
-- stays ticked when others are added or moved.
CREATE TABLE month_works_done (
    garden_id uuid NOT NULL,
    year integer NOT NULL,
    month integer NOT NULL,
    work text NOT NULL,
    PRIMARY KEY (garden_id, year, month, work),
    FOREIGN KEY (garden_id, month) REFERENCES month_works (garden_id, month) ON DELETE CASCADE
);
