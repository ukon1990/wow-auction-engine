-- Sale figures estimated from our own snapshots, so sale rate and sold per day do not depend on TSM.
-- time_left of the last sighting tells an expired listing from a sold or cancelled one.
-- Nullable and additive, so the previous app version keeps working while it ignores the column and the table.
ALTER TABLE auction_price
    ADD COLUMN time_left TINYINT NULL;

-- One sparse row per variant (auction row) and UTC day on which listings of it ended.
CREATE TABLE auction_sale_daily
(
    auction_id         VARCHAR(70) NOT NULL,
    `date`             DATE        NOT NULL,
    sold_quantity      INT         NOT NULL DEFAULT 0,
    expired_quantity   INT         NOT NULL DEFAULT 0,
    cancelled_quantity INT         NOT NULL DEFAULT 0,
    sold_value         BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (auction_id, `date`),
    CONSTRAINT auction_sale_daily_auction_fk
        FOREIGN KEY (auction_id) REFERENCES auction (id) ON DELETE CASCADE
);

-- For the retention cleanup, which deletes by date alone.
CREATE INDEX auction_sale_daily_date_idx ON auction_sale_daily (`date`);
