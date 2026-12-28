-- A photo of the garden in general, which someone looked at and gave no section or plant on purpose. The apps don't ask
-- about it any more when they help to put photos in order.
ALTER TABLE photos ADD COLUMN general boolean NOT NULL DEFAULT false;
