package com.meter.fieldwork.photo;

import com.meter.fieldwork.global.ApiException;
import com.meter.fieldwork.global.ApiResult;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/photo-history")
public class PhotoHistoryController {
  private final JdbcTemplate db;
  private static final int PAGE_SIZE = 50;
  private static final DateTimeFormatter SEOUL =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Seoul"));
  private static final String[] COLUMNS = {
    "변경 시각 (한국시간)", "수용가 ID", "수용가번호", "사진 구분", "변경", "작업자", "작업자 ID", "중블록", "소블록", "관리번호", "계량기번호"
  };

  public PhotoHistoryController(JdbcTemplate db) {
    this.db = db;
  }

  record Entry(
      long id,
      Instant changedAt,
      long siteId,
      String consumerNumber,
      String slot,
      String action,
      String actorName,
      long actorId,
      String middleBlockId,
      String smallBlockId,
      String managementNo,
      String meterNo,
      boolean siteExists) {}

  record Page(List<Entry> items, Long nextCursor) {}

  public record Filters(
      java.time.LocalDate startDate,
      java.time.LocalDate endDate,
      String middleBlockId,
      String smallBlockId) {}

  private List<Entry> entries(long before, int limit, Filters filter) {
    if (filter.startDate() != null
        && filter.endDate() != null
        && filter.startDate().isAfter(filter.endDate()))
      throw new ApiException(400, "INVALID_DATE_RANGE", "시작일과 종료일을 확인하세요.");
    var args = new java.util.ArrayList<Object>();
    var where = new StringBuilder(" where h.id < ?");
    args.add(before);
    var zone = ZoneId.of("Asia/Seoul");
    if (filter.startDate() != null) {
      where.append(" and h.changed_at>=?");
      args.add(java.sql.Timestamp.from(filter.startDate().atStartOfDay(zone).toInstant()));
    }
    if (filter.endDate() != null) {
      where.append(" and h.changed_at<?");
      args.add(
          java.sql.Timestamp.from(filter.endDate().plusDays(1).atStartOfDay(zone).toInstant()));
    }
    if (filter.middleBlockId() != null && !filter.middleBlockId().isBlank()) {
      where.append(" and h.middle_block=?");
      args.add(filter.middleBlockId());
    }
    if (filter.smallBlockId() != null && !filter.smallBlockId().isBlank()) {
      where.append(" and h.small_block=?");
      args.add(filter.smallBlockId());
    }
    args.add(limit);

    return db.query(
        """
        select h.*, exists(select 1 from worksites s where s.id=h.site_id) as site_exists,
          case action when 'ADD' then '등록' when 'REPLACE' then '교체' when 'DELETE' then '삭제' end action_label,
          case slot when 'OVERVIEW' then '원경사진' when 'START_CLOSEUP' then 'START 근경사진'
            when 'END_CLOSEUP' then 'END 근경사진' when 'TEMPORARY' then '임시용 사진'
            when 'EXTRA_1' then '계량기 교체 전' when 'EXTRA_2' then '계량기 교체 후' else slot end slot_label
        from photo_history h
        """
            + where
            + " order by h.id desc limit ?",
        (rs, row) ->
            new Entry(
                rs.getLong("id"),
                rs.getTimestamp("changed_at").toInstant(),
                rs.getLong("site_id"),
                rs.getString("consumer_number"),
                rs.getString("slot_label"),
                rs.getString("action_label"),
                rs.getString("actor_name"),
                rs.getLong("actor_id"),
                rs.getString("middle_block"),
                rs.getString("small_block"),
                rs.getString("management_number"),
                rs.getString("meter_number"),
                rs.getBoolean("site_exists")),
        args.toArray());
  }

  @GetMapping
  ApiResult<?> page(@RequestParam(required = false) Long before, @ModelAttribute Filters filters) {
    if (before != null && before < 1)
      throw new ApiException(400, "INVALID_CURSOR", "잘못된 이력 조회 위치입니다.");
    var rows = entries(before == null ? Long.MAX_VALUE : before, PAGE_SIZE + 1, filters);
    if (rows.size() <= PAGE_SIZE) return ApiResult.ok(new Page(rows, null));
    return ApiResult.ok(new Page(rows.subList(0, PAGE_SIZE), rows.get(PAGE_SIZE - 1).id()));
  }

  private static org.apache.poi.xssf.streaming.SXSSFSheet newSheet(SXSSFWorkbook book) {
    int number = book.getNumberOfSheets() + 1;
    var sheet = book.createSheet(number == 1 ? "사진 변경 이력" : "사진 변경 이력 " + number);
    var header = sheet.createRow(0);
    sheet.createFreezePane(0, 1);
    for (int i = 0; i < COLUMNS.length; i++) {
      header.createCell(i).setCellValue(COLUMNS[i]);
      sheet.setColumnWidth(i, 23 * 256);
    }
    return sheet;
  }

  @GetMapping("/excel")
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public void excel(HttpServletResponse response, @ModelAttribute Filters filters)
      throws IOException {
    response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    response.setHeader("Content-Disposition", "attachment; filename=photo-history.xlsx");
    try (var book = new SXSSFWorkbook(100)) {
      book.setCompressTempFiles(true);
      var sheet = newSheet(book);
      int row = 1;
      long cursor = Long.MAX_VALUE;
      while (true) {
        var batch = entries(cursor, 1024, filters);
        if (batch.isEmpty()) break;
        for (var event : batch) {
          if (row == org.apache.poi.ss.SpreadsheetVersion.EXCEL2007.getMaxRows()) {
            sheet = newSheet(book);
            row = 1;
          }
          var cells = sheet.createRow(row++);
          String[] values = {
            SEOUL.format(event.changedAt()),
            Long.toString(event.siteId()),
            event.consumerNumber(),
            event.slot(),
            event.action(),
            event.actorName(),
            Long.toString(event.actorId()),
            event.middleBlockId(),
            event.smallBlockId(),
            event.managementNo(),
            event.meterNo()
          };
          for (int i = 0; i < values.length; i++) cells.createCell(i).setCellValue(values[i]);
          cursor = event.id();
        }
      }
      book.write(response.getOutputStream());
    }
  }
}
