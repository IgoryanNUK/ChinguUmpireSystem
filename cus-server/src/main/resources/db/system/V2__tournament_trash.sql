-- Registry-only soft deletion. Tournament databases and all their contents remain intact.
ALTER TABLE tournaments ADD COLUMN deleted_at timestamptz;
