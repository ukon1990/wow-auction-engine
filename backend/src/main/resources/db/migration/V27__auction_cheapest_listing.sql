-- Track how long the cheapest raw auction of each aggregated variant row has stayed the cheapest.
-- cheapest_quantity lets a partially bought commodity listing (same id, fewer units) count as selling.
-- Nullable and additive, so the previous app version keeps working while it ignores the columns.
ALTER TABLE auction
    ADD COLUMN cheapest_auction_id BIGINT NULL,
    ADD COLUMN cheapest_quantity INT NULL,
    ADD COLUMN cheapest_since DATETIME(6) NULL;
