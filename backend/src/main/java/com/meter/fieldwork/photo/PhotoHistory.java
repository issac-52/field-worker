package com.meter.fieldwork.photo;

import org.springframework.jdbc.core.JdbcTemplate;

public final class PhotoHistory {
  private PhotoHistory() {}

  // Snapshot identifiers while the site and photo still exist in the same transaction.
  private static final String INSERT =
      """
      insert into photo_history(action,site_id,consumer_number,photo_id,slot,actor_id,actor_name,middle_block,small_block,management_number,meter_number)
      select ?,p.site_id,s.consumer_number,p.id,p.slot,u.id,u.nickname,s.middle_block,s.small_block,s.management_number,s.meter_number
      from photos p join worksites s on s.id=p.site_id join users u on u.id=?
      """;

  // Allocate event IDs in commit order across sites so a polling reader cannot skip an in-flight
  // ID.
  private static void serializeEvents(JdbcTemplate db) {
    db.execute("lock table photo_history in share row exclusive mode");
  }

  static void record(JdbcTemplate db, String action, long actor, long site, String slot) {
    serializeEvents(db);
    db.update(INSERT + " where p.site_id=? and p.slot=?", action, actor, site, slot);
    db.update("update worksites set photos_updated_at=clock_timestamp() where id=?", site);
  }

  public static void recordPrunedPhotos(JdbcTemplate db, long actor) {
    serializeEvents(db);
    db.update(INSERT + " join prune_targets t on t.id=p.site_id", "DELETE", actor);
  }
}
