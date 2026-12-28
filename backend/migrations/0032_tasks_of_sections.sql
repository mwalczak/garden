-- Work in a whole section, and the product it needs.
ALTER TABLE tasks
    ADD section_id uuid,
    ADD product_id uuid,
    ADD FOREIGN KEY (garden_id, section_id) REFERENCES sections (garden_id, id) ON DELETE SET NULL (section_id),
    ADD FOREIGN KEY (garden_id, product_id) REFERENCES products (garden_id, id) ON DELETE SET NULL (product_id);
CREATE INDEX tasks_section_id ON tasks (garden_id, section_id);
CREATE INDEX tasks_product_id ON tasks (garden_id, product_id);
