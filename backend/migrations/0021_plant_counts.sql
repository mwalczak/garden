-- How many plants of a species grow in a section, said by the user. A plant on the plan may stand for a clump or a part of a
-- row, so they aren't counted from there; null when nobody said.
ALTER TABLE species_sections ADD plant_count integer CHECK (plant_count > 0);
