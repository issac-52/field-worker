package com.meter.fieldwork.photo;

import com.meter.fieldwork.global.ApiException;
import com.meter.fieldwork.global.ApiResult;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
class PhotoEventController {
  private final JdbcTemplate db;

  PhotoEventController(JdbcTemplate db) {
    this.db = db;
  }

  record Event(
      long eventId,
      long siteId,
      String middleBlockId,
      String slot,
      String action,
      long photoId,
      Long previousPhotoId,
      Instant at,
      long workerId,
      String workerName) {}

  record Batch(List<Event> items, long nextCursor, boolean hasMore) {}

  @GetMapping("/api/photo-events")
  ApiResult<?> events(
      @RequestParam(required = false) Instant since,
      @RequestParam(defaultValue = "0") long after,
      @RequestParam(defaultValue = "100") int pageSize) {
    if (after < 0 || pageSize < 1 || pageSize > 500)
      throw new ApiException(400, "INVALID_PAGE", "조회 위치 또는 조회 건수를 확인하세요.");
    var events =
        db.query(
            """
            select *,case action when 'ADD' then 'CREATED' when 'REPLACE' then 'REPLACED'
              when 'DELETE' then 'DELETED' end as event_action from photo_history where id>?
            """
                + (since == null ? "" : " and changed_at>=?")
                + " order by id limit ?",
            (rs, n) -> {
              long photo = rs.getLong("photo_id");
              String action = rs.getString("event_action");
              return new Event(
                  rs.getLong("id"),
                  rs.getLong("site_id"),
                  rs.getString("middle_block"),
                  rs.getString("slot"),
                  action,
                  photo,
                  "REPLACED".equals(action) ? photo : null,
                  rs.getTimestamp("changed_at").toInstant(),
                  rs.getLong("actor_id"),
                  rs.getString("actor_name"));
            },
            since == null
                ? new Object[] {after, pageSize + 1}
                : new Object[] {after, Timestamp.from(since), pageSize + 1});
    boolean more = events.size() > pageSize;
    var items = more ? events.subList(0, pageSize) : events;
    return ApiResult.ok(
        new Batch(items, items.isEmpty() ? after : items.getLast().eventId(), more));
  }
}
