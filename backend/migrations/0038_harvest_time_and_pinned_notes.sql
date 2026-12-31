-- A harvest can last: `harvested_on` is then its first day. The cover is the photo shown first; one that is not of this harvest
-- (any more) is left out by the apps, so it is not a foreign key and may be sent before its photo.
ALTER TABLE harvests
    ADD last_on        date CHECK (last_on > harvested_on),
    ADD cover_photo_id uuid,
    ADD traits         text[] NOT NULL DEFAULT '{}';

-- Kept at the top of the conclusions.
ALTER TABLE season_notes ADD pinned boolean NOT NULL DEFAULT false;
