ALTER TABLE photos ADD COLUMN sha256 varchar(64);
ALTER TABLE worksites ADD COLUMN photos_updated_at timestamptz;
UPDATE worksites s SET photos_updated_at = changes.at
FROM (SELECT site_id, max(at) at FROM (
    SELECT site_id, created_at at FROM photos
    UNION ALL SELECT site_id, changed_at FROM photo_history
) versions GROUP BY site_id) changes WHERE s.id = changes.site_id;
ALTER TABLE photo_history ADD COLUMN middle_block text, ADD COLUMN small_block text,
    ADD COLUMN management_number text, ADD COLUMN meter_number text;
CREATE INDEX photo_history_block_page ON photo_history(middle_block, id DESC);
CREATE INDEX photo_history_time ON photo_history(changed_at);
