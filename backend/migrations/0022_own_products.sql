-- What a product is for, in the words of a shop, and when its package was opened.
ALTER TABLE products
    -- Until now the list was only of plant protection products.
    ADD category text NOT NULL DEFAULT 'protection',
    ADD opened_on date,
    -- Made by the user, by a recipe that stays when a batch of it is used up.
    ADD homemade boolean NOT NULL DEFAULT false,
    ADD ingredients text,
    ADD recipe text,
    ADD preparation_time text;

-- Each time a homemade product was made.
CREATE TABLE product_batches (
    id           uuid PRIMARY KEY,
    garden_id    uuid NOT NULL REFERENCES gardens (id) ON DELETE CASCADE,
    product_id   uuid NOT NULL,
    made_on      date NOT NULL,
    amount       double precision CHECK (amount >= 0),
    unit         text,
    notes        text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (garden_id, product_id) REFERENCES products (garden_id, id) ON DELETE CASCADE
);
CREATE INDEX product_batches_product_id ON product_batches (garden_id, product_id);
