-- Where a visit came from (docs/analytics.md): the referrer's path when the other site sends it (never the query
-- string), and the tag from the landing URL (`ref` or `utm_source/utm_campaign`) on the first page view.
ALTER TABLE analytics_event
    ADD COLUMN referrer_path VARCHAR(255) NULL AFTER referrer_host,
    ADD COLUMN referrer_tag  VARCHAR(64)  NULL AFTER referrer_path;
