package com.meter.fieldwork.photo;

import org.springframework.jdbc.core.JdbcTemplate;

public final class PhotoHistory {
  private PhotoHistory() {}

  // Snapshot identifiers while the site and photo still exist in the same transaction.
  private static final String INSERT =
      """
      insert into photo_history(action,site_id,consumer_number,photo_id,slot,actor_id,actor_name)
      select ?,p.site_id,s.consumer_number,p.id,p.slot,u.id,u.nickname
      from photos p join worksites s on s.id=p.site_id join users u on u.id=?
      """;

  static void record(JdbcTemplate db, String action, long actor, long site, String slot) {
    db.update(INSERT + " where p.site_id=? and p.slot=?", action, actor, site, slot);
  }

  public static void recordPrunedPhotos(JdbcTemplate db, long actor) {
    db.update(INSERT + " join prune_targets t on t.id=p.site_id", "DELETE", actor);
  }
}
