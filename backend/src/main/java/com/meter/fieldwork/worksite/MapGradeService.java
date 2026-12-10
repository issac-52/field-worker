package com.meter.fieldwork.worksite;

import com.meter.fieldwork.global.ApiException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.eventusermodel.XSSFSheetXMLHandler;
import org.apache.poi.xssf.usermodel.XSSFComment;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.xml.sax.InputSource;

@Service
class MapGradeService {
  private final NamedParameterJdbcTemplate db;

  MapGradeService(NamedParameterJdbcTemplate db) {
    this.db = db;
  }

  @Transactional
  public void setChecked(long id, boolean checked) {
    int updated =
        db.update(
            "update worksites set map_grade_three_checked=:checked where id=:id and"
                + " map_grade_three",
            Map.of("id", id, "checked", checked));
    if (updated == 0) throw new ApiException(409, "NOT_GRADE_THREE", "3등급 표시 대상인지 다시 확인하세요.");
  }

  @Transactional
  public Map<String, Object> replace(InputStream input) {
    Set<String> numbers = readGradeThree(input);
    WorksiteRegistrationLock.acquire(db.getJdbcTemplate());
    var result =
        db.queryForMap(
            """
            with matched as materialized (
              select id, latitude, longitude from worksites where consumer_number in (:numbers)
            ), changed as (
              update worksites s set map_grade_three = exists(select 1 from matched m where m.id=s.id),
                map_grade_three_checked = false
              where exists(select 1 from matched)
                and s.map_grade_three is distinct from exists(select 1 from matched m where m.id=s.id)
              returning s.id
            )
            select count(*) as matched,
                   count(*) filter (where latitude is not null and longitude is not null
                      and (latitude<>0 or longitude<>0)) as "withCoordinates",
                   :requested - count(*) as unmatched
            from matched
            """,
            Map.of("numbers", numbers, "requested", numbers.size()));
    if (((Number) result.get("matched")).longValue() == 0)
      throw new ApiException(400, "NO_MATCHING_SITES", "일치하는 수용가번호가 없습니다. 기존 표시를 유지했습니다.");
    result.put("requested", numbers.size());
    return result;
  }

  static Set<String> readGradeThree(InputStream input) {
    try {
      var temp = Files.createTempFile("fieldwork-map-rank-", ".xlsx");
      try {
        Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING);
        try (var pkg = OPCPackage.open(temp.toFile(), PackageAccess.READ)) {
          var reader = new XSSFReader(pkg);
          reader.setUseReadOnlySharedStringsTable(true);
          var sheets = (XSSFReader.SheetIterator) reader.getSheetsData();
          while (sheets.hasNext()) {
            try (var sheet = sheets.next()) {
              if (!"전체 순위".equals(sheets.getSheetName())) continue;
              var rows = new RankRows();
              var parser = XMLHelper.newXMLReader();
              parser.setContentHandler(
                  new XSSFSheetXMLHandler(
                      reader.getStylesTable(),
                      null,
                      reader.getSharedStringsTable(),
                      rows,
                      new DataFormatter(),
                      false));
              parser.parse(new InputSource(sheet));
              if (!rows.numbers.isEmpty()) return rows.numbers;
              break;
            }
          }
        }
      } finally {
        Files.deleteIfExists(temp);
      }
    } catch (ApiException error) {
      throw error;
    } catch (Exception error) {
      throw invalid("전체 순위 시트가 있는 XLSX 파일을 확인하세요.");
    }
    throw invalid("전체 순위 시트에 3등급 수용가가 있는지 확인하세요.");
  }

  private static ApiException invalid(String message) {
    return new ApiException(400, "INVALID_RANK_WORKBOOK", message);
  }

  private static class RankRows implements XSSFSheetXMLHandler.SheetContentsHandler {
    final Set<String> numbers = new HashSet<>();
    String grade;
    String consumerNumber;
    boolean header;

    public void startRow(int index) {
      grade = "";
      consumerNumber = "";
    }

    public void cell(String address, String value, XSSFComment comment) {
      if (address.matches("D[0-9]+")) grade = value.strip();
      if (address.matches("J[0-9]+")) consumerNumber = value.strip();
    }

    public void endRow(int index) {
      if (index == 3) {
        header = "등급".equals(grade) && "수용가번호".equals(consumerNumber);
        if (!header) throw invalid("전체 순위 시트 4행의 등급(D열)과 수용가번호(J열)를 확인하세요.");
      }
      if (index <= 3 || !(grade.equals("3") || grade.equals("③") || grade.startsWith("③ "))) return;
      if (!header || !consumerNumber.matches("[0-9]{12}"))
        throw invalid("전체 순위 시트 " + (index + 1) + "행의 3등급 수용가번호를 확인하세요.");
      numbers.add(consumerNumber);
      if (numbers.size() > 20000) throw invalid("3등급 수용가는 최대 20,000건까지 등록할 수 있습니다.");
    }
  }
}
