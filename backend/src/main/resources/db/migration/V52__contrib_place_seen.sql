-- Sightings (TradewrightSourcesDB npcs[].seenPlaces): where a player stood when the NPC came into view, so only near it.
-- A flag in the key, so one spot can be both a loot place and a sighting; existing rows stay loot places (default).
ALTER TABLE contrib_place
    ADD COLUMN seen BOOLEAN NOT NULL DEFAULT FALSE,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (collector_id, game_version_id, kind, ref_id, map_id, x, y, seen);
