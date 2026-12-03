-- The sale estimate reads every listing of the previous snapshot ordered by auction_id. With only an
-- update_history_id index each row is a random lookup into the table; this index answers the read on its own,
-- already sorted. It also serves the update_history_id foreign key, so the old index goes.
ALTER TABLE auction_price
    ADD INDEX idx_auction_price_history_auction (update_history_id, auction_id, buyout, quantity, time_left),
    DROP INDEX auction_price_update_history_id_fk,
    ALGORITHM = INPLACE,
    LOCK = NONE;
