package com.meter.fieldwork.photo;

import com.meter.fieldwork.global.ApiException;
import com.meter.fieldwork.global.ApiResult;
import com.meter.fieldwork.inspection.InspectionRules.Phase;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/exports/photos")
public class PhotoExportController {
  private final NamedParameterJdbcTemplate db;
  private final ObjectStorage storage;

  public PhotoExportController(NamedParameterJdbcTemplate db, ObjectStorage storage) {
    this.db = db;
    this.storage = storage;
  }

  public record Filter(
      Long siteId,
      String middleBlock,
      String smallBlock,
      LocalDate workDate,
      Phase inspectionPhase) {
    String from(MapSqlParameterSource params) {
      String sql = " from photos p join worksites s on s.id=p.site_id where true";
      if (siteId != null) {
        sql += " and s.id=:site";
        params.addValue("site", siteId);
      }
      if (middleBlock != null && !middleBlock.isBlank()) {
        sql += " and s.middle_block=:middle";
        params.addValue("middle", middleBlock);
      }
      if (smallBlock != null && !smallBlock.isBlank()) {
        sql += " and s.small_block=:small";
        params.addValue("small", smallBlock);
      }
      if (inspectionPhase != null && workDate == null) throw new IllegalArgumentException();
      if (workDate != null) {
        sql +=
            " and exists(select 1 from inspections i where i.site_id=s.id and"
                + " i.inspection_date=:day";
        params.addValue("day", workDate);
        if (inspectionPhase != null) {
          sql += " and i.phase=:phase";
          params.addValue("phase", inspectionPhase.name());
        }
        sql += ")";
      }
      return sql;
    }
  }

  @GetMapping("/check")
  ApiResult<?> check(@ModelAttribute Filter filter) {
    var params = new MapSqlParameterSource();
    long count = db.queryForObject("select count(*)" + filter.from(params), params, Long.class);
    if (count == 0) throw empty();
    return ApiResult.ok(Map.of("count", count));
  }

  private record Photo(long site, String slot, String key, String type) {}

  @GetMapping
  void download(@ModelAttribute Filter filter, HttpServletResponse response) throws IOException {
    var params = new MapSqlParameterSource();
    var photos =
        db.query(
            "select p.site_id,p.slot,p.object_key,p.content_type"
                + filter.from(params)
                + " order by p.site_id,p.id",
            params,
            (rs, n) -> new Photo(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)));
    if (photos.isEmpty()) throw empty();
    response.setContentType("application/zip");
    response.setHeader("Cache-Control", "no-store");
    response.setHeader(
        "Content-Disposition",
        "attachment; filename=fieldwork-photos"
            + (filter.workDate() == null ? "" : "-" + filter.workDate())
            + ".zip");
    var zip = new ZipOutputStream(response.getOutputStream());
    for (Photo photo : photos) {
      byte[] image = storage.get(photo.key());
      var entry =
          new ZipEntry(
              "site-"
                  + photo.site()
                  + "/"
                  + photo.slot()
                  + ("image/png".equals(photo.type()) ? ".png" : ".jpg"));
      var crc = new CRC32();
      crc.update(image);
      entry.setMethod(ZipEntry.STORED);
      entry.setSize(image.length);
      entry.setCrc(crc.getValue());
      zip.putNextEntry(entry);
      zip.write(image);
      zip.closeEntry();
    }
    // Only write the central directory once all source objects were received.
    zip.close();
  }

  private static ApiException empty() {
    return new ApiException(404, "NO_PHOTOS", "선택한 조건에 저장된 사진이 없습니다.");
  }
}
