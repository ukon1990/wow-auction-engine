-- What a collector's Tradewright addon read about an NPC (see NpcFacts in the OpenAPI spec). Nullable columns only,
-- so the previous app version keeps working. Levels and seen counts only widen on re-upload; the other facts take the
-- newest upload's value when it has one. contrib_npc.faction stays: it is the faction of the players who saw the NPC.
ALTER TABLE contrib_npc
    ADD COLUMN title VARCHAR(128) DEFAULT NULL,
    ADD COLUMN level_min SMALLINT DEFAULT NULL,
    ADD COLUMN level_max SMALLINT DEFAULT NULL,
    ADD COLUMN classification VARCHAR(16) DEFAULT NULL,
    ADD COLUMN creature_type_id SMALLINT DEFAULT NULL,
    ADD COLUMN creature_type VARCHAR(64) DEFAULT NULL,
    ADD COLUMN family VARCHAR(64) DEFAULT NULL,
    ADD COLUMN race VARCHAR(64) DEFAULT NULL,
    ADD COLUMN skin VARCHAR(16) DEFAULT NULL,
    ADD COLUMN reaction_alliance VARCHAR(8) DEFAULT NULL,
    ADD COLUMN reaction_horde VARCHAR(8) DEFAULT NULL,
    ADD COLUMN seen_at_once SMALLINT DEFAULT NULL,
    ADD COLUMN seen_in_window SMALLINT DEFAULT NULL;
