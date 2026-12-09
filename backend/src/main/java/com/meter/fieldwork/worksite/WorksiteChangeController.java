package com.meter.fieldwork.worksite;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meter.fieldwork.global.ApiException;
import com.meter.fieldwork.global.ApiResult;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/sites/{siteId}/changes")
class WorksiteChangeController {
  private static final int PAGE_SIZE = 20;
  private final JdbcTemplate db;
  private final ObjectMapper json;

  // Manual edits store full site snapshots. Excel import and repair store changed fields only.
  private record Field(String label, String... keys) {}

  private static final List<Field> FIELDS =
      List.of(
          new Field("비고", "note"),
          new Field("수용가번호", "consumerNumber", "consumer_number", "source.C"),
          new Field("관리번호", "managementNo", "management_number", "source.BE"),
          new Field("성명", "name", "source.D"),
          new Field("새주소", "address", "source.E"),
          new Field("기존 주소", "oldAddress", "old_address", "source.F"),
          new Field("중블록", "middleBlockId", "middle_block", "source.B"),
          new Field("소블록", "smallBlockId", "small_block", "source.BB"),
          new Field("계량기번호", "meterNo", "meter_number", "source.G"),
          new Field("계량기 유무", "meterPresenceRaw", "meter_presence_raw", "source.H"),
          new Field("업종", "industry", "source.I"),
          new Field("구경", "meterDiameter", "source.J"),
          new Field("가구수", "householdCount", "source.K"),
          new Field("하 (원본)", "sewerRaw", "source.L"),
          new Field("상호", "businessName", "source.AX"),
          new Field("급수전번호", "waterNo", "source.AZ"),
          new Field("기존 검침담당", "sourceReader", "source.BC"),
          new Field("정례검침일", "regularReadingDay", "source.BD"),
          new Field("위도", "latitude"),
          new Field("경도", "longitude"));

  WorksiteChangeController(JdbcTemplate db, ObjectMapper json) {
    this.db = db;
    this.json = json;
  }

  record Change(String field, String before, String after) {}

  record Entry(
      long id,
      long actorId,
      String actorName,
      Instant changedAt,
      List<Change> changes,
      String repeatCondition) {}

  record Page(List<Entry> items, Long nextCursor) {}

  @GetMapping
  ApiResult<?> changes(@PathVariable long siteId, @RequestParam(required = false) Long before) {
    if (before != null && before < 1)
      throw new ApiException(400, "INVALID_CURSOR", "잘못된 조회 위치입니다.");
    var rows =
        db.query(
            """
            select e.id,e.actor_id,u.nickname,e.changed_at,e.before_value::text,e.after_value::text,e.closed_visit
            from worksite_edits e join users u on u.id=e.actor_id
            where e.site_id=? and e.id<? order by e.id desc limit ?
            """,
            (rs, row) -> {
              var previous = parse(rs.getString("before_value"));
              var current = parse(rs.getString("after_value"));
              var changes = new ArrayList<Change>();
              String oldCondition = conditionText(previous), newCondition = conditionText(current);
              if (!Objects.equals(oldCondition, newCondition))
                changes.add(new Change("특이사항", oldCondition, newCondition));
              for (Field field : FIELDS) {
                String oldValue = fieldValue(previous, field),
                    newValue = fieldValue(current, field);
                if (!Objects.equals(oldValue, newValue))
                  changes.add(new Change(field.label(), oldValue, newValue));
              }
              String repeatCondition =
                  changes.isEmpty() && rs.getBoolean("closed_visit") ? newCondition : null;
              return new Entry(
                  rs.getLong("id"),
                  rs.getLong("actor_id"),
                  rs.getString("nickname"),
                  rs.getTimestamp("changed_at").toInstant(),
                  changes,
                  repeatCondition);
            },
            siteId,
            before == null ? Long.MAX_VALUE : before,
            PAGE_SIZE + 1);
    if (rows.size() <= PAGE_SIZE) return ApiResult.ok(new Page(rows, null));
    return ApiResult.ok(new Page(rows.subList(0, PAGE_SIZE), rows.get(PAGE_SIZE - 1).id()));
  }

  private JsonNode parse(String snapshot) {
    try {
      return json.readTree(snapshot);
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("Invalid worksite audit snapshot", error);
    }
  }

  private static String fieldValue(JsonNode snapshot, Field field) {
    for (String key : field.keys()) {
      if (snapshot.has(key)) {
        String value = snapshot.get(key).asText("");
        return value.isBlank() ? null : value;
      }
    }
    return null;
  }

  private static String conditionText(JsonNode snapshot) {
    var condition = snapshot.path("specialCondition");
    String code = condition.path("code").asText("");
    if (code.isEmpty()) return null;
    try {
      var state = SpecialCondition.valueOf(code);
      String description = condition.path("description").asText("").strip();
      return state == SpecialCondition.OTHER && !description.isEmpty()
          ? state.label + " · " + description
          : state.label;
    } catch (IllegalArgumentException ignored) {
      return code;
    }
  }
}
