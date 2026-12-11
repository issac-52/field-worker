package com.meter.fieldwork.worksite;

import com.meter.fieldwork.global.ApiException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class FieldRevisitService {
  private final NamedParameterJdbcTemplate db;

  FieldRevisitService(NamedParameterJdbcTemplate db) {
    this.db = db;
  }

  record UploadResult(
      int requested,
      int graySkipped,
      int matched,
      int removed,
      int withoutCoordinates,
      List<Integer> missingRows) {}

  @Transactional
  public UploadResult replace(InputStream input) {
    var workbook = FieldRevisitWorkbook.read(input);
    var entries = workbook.entries();
    WorksiteRegistrationLock.acquire(db.getJdbcTemplate());
    if (entries.isEmpty()) {
      int removed = db.getJdbcTemplate().update("delete from field_revisits");
      return new UploadResult(0, workbook.graySkipped(), 0, removed, 0, List.of());
    }
    var matches =
        db.queryForList(
            """
            select id, consumer_number, (latitude is not null and longitude is not null
              and (latitude<>0 or longitude<>0)) as located
            from worksites where consumer_number in (:numbers)
            """,
            Map.of("numbers", entries.keySet()));
    if (matches.isEmpty())
      throw new ApiException(400, "NO_MATCHING_SITES", "일치하는 수용가번호가 없습니다. 기존 재방문 명단을 유지했습니다.");

    Map<String, Map<String, Object>> byNumber = new LinkedHashMap<>();
    for (var match : matches) byNumber.put((String) match.get("consumer_number"), match);

    var writes = new ArrayList<Object[]>();
    var missingRows = new ArrayList<Integer>();
    int withoutCoordinates = 0;
    for (var item : entries.entrySet()) {
      var entry = item.getValue();
      var match = byNumber.get(item.getKey());
      if (match == null) {
        missingRows.add(entry.rowNumber());
      } else {
        writes.add(new Object[] {match.get("id"), entry.reason()});
        if (!Boolean.TRUE.equals(match.get("located"))) withoutCoordinates++;
      }
    }
    db.getJdbcTemplate()
        .batchUpdate(
            """
            insert into field_revisits(site_id,reason) values (?,?)
            on conflict (site_id) do update set reason=excluded.reason
            where field_revisits.reason is distinct from excluded.reason
            """,
            writes);
    int removed =
        db.update(
            "delete from field_revisits where site_id not in (:matched)",
            Map.of("matched", matches.stream().map(row -> row.get("id")).toList()));
    return new UploadResult(
        entries.size(),
        workbook.graySkipped(),
        matches.size(),
        removed,
        withoutCoordinates,
        missingRows);
  }

  public void setChecked(long id, boolean checked) {
    int updated =
        db.update(
            "update field_revisits set checked=:checked where site_id=:id",
            Map.of("id", id, "checked", checked));
    if (updated == 0) throw new ApiException(404, "FIELD_REVISIT_NOT_FOUND", "등록된 현장재방문 건이 없습니다.");
  }
}
