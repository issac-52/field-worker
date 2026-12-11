package com.meter.fieldwork.worksite;

import com.meter.fieldwork.global.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

record FieldRevisitWorkbook(Map<String, Entry> entries, int graySkipped) {
  private static final byte[] COMPLETED_GRAY = {(byte) 217, (byte) 217, (byte) 217};

  record Entry(int rowNumber, String reason) {}

  static FieldRevisitWorkbook read(InputStream input) {
    try (var workbook = new XSSFWorkbook(input)) {
      var sheet = workbook.getSheet("전체");
      if (sheet == null) throw invalid("‘전체’ 시트가 있는 XLSX 파일을 선택하세요.");
      if (sheet.getLastRowNum() >= 20_000) throw invalid("재방문 엑셀은 20,000행까지 읽을 수 있습니다.");
      var formatter = new DataFormatter();
      var header = header(sheet, formatter);
      Map<String, Entry> entries = new LinkedHashMap<>();
      int graySkipped = 0;
      for (int i = header.row + 1; i <= sheet.getLastRowNum(); i++) {
        var row = sheet.getRow(i);
        if (row == null) continue;
        var kind = row.getCell(header.kind);
        if (!"현장재방문".equals(formatter.formatCellValue(kind).strip())) continue;
        if (isCompleted(kind)) {
          graySkipped++;
          continue;
        }
        String consumer = text(row, header.consumer, formatter);
        String reason = text(row, header.reason, formatter);
        int rowNumber = i + 1;
        if (!consumer.matches("[0-9]{12}") || reason.isEmpty() || reason.length() > 1000)
          throw invalid("‘전체’ 시트 " + rowNumber + "행의 수용가번호(12자리)와 사유(1~1,000자)를 확인하세요.");
        if (entries.putIfAbsent(consumer, new Entry(rowNumber, reason)) != null)
          throw invalid("‘전체’ 시트 " + rowNumber + "행의 수용가번호가 중복됩니다.");
      }
      if (entries.isEmpty() && graySkipped == 0) throw invalid("‘전체’ 시트에 현장재방문 행이 없습니다.");
      return new FieldRevisitWorkbook(entries, graySkipped);
    } catch (ApiException error) {
      throw error;
    } catch (IOException | RuntimeException error) {
      throw invalid("재방문 XLSX 파일을 읽을 수 없습니다.");
    }
  }

  private record Header(int row, int kind, int reason, int consumer) {}

  private static Header header(XSSFSheet sheet, DataFormatter formatter) {
    for (int i = 0; i <= Math.min(19, sheet.getLastRowNum()); i++) {
      var row = sheet.getRow(i);
      if (row == null) continue;
      Map<String, Integer> columns = new LinkedHashMap<>();
      for (var cell : row)
        columns.put(formatter.formatCellValue(cell).strip(), cell.getColumnIndex());
      if (columns.keySet().containsAll(java.util.List.of("종류", "사유", "수용가번호")))
        return new Header(i, columns.get("종류"), columns.get("사유"), columns.get("수용가번호"));
    }
    throw invalid("‘전체’ 시트의 종류·사유·수용가번호 열을 확인하세요.");
  }

  private static boolean isCompleted(XSSFCell kind) {
    var style = kind.getCellStyle();
    var fill = style.getFillForegroundXSSFColor();
    return style.getFillPattern() == FillPatternType.SOLID_FOREGROUND
        && fill != null
        && Arrays.equals(COMPLETED_GRAY, fill.getRGB());
  }

  private static String text(XSSFRow row, int column, DataFormatter formatter) {
    return formatter.formatCellValue(row.getCell(column)).strip();
  }

  private static ApiException invalid(String message) {
    return new ApiException(400, "INVALID_REVISIT_WORKBOOK", message);
  }
}
