-- What to buy for the garden. An item that was bought stays, to be put on the list again.
CREATE TABLE shopping_items (
    id          uuid PRIMARY KEY,
    garden_id   uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    name        text NOT NULL,
    kind        text NOT NULL,
    amount      double precision CHECK (amount >= 0),
    unit        text,
    notes       text,
    bought_on   date,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (garden_id, id)
);
