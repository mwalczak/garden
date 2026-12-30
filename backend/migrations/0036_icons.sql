-- Pictures that stand for species on the plan and in lists, in place of an emoji (`routes/icons.rs`). Those without a garden
-- are for all of them. The picture is a square PNG made by the server from what was sent (`icons.rs`), so it is kept here.
CREATE TABLE icons (
    id          uuid PRIMARY KEY,
    garden_id   uuid REFERENCES gardens (id) ON DELETE CASCADE,
    -- Stays the same whatever the icon is called; species refer to it.
    key         text NOT NULL,
    name        text NOT NULL,
    kind        text NOT NULL,
    -- Other names it is found by.
    keywords    text[] NOT NULL DEFAULT '{}',
    -- Of the picture: another one has another hash.
    hash        text NOT NULL,
    picture     bytea NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX icons_key_of_garden ON icons (garden_id, key) WHERE garden_id IS NOT NULL;
CREATE UNIQUE INDEX icons_key_shared ON icons (key) WHERE garden_id IS NULL;

-- Not a foreign key, as it can be of the garden or shared; without such an icon the emoji is shown.
ALTER TABLE species ADD COLUMN icon_key text;
