package com.meter.fieldwork.excel;

import com.meter.fieldwork.global.ApiResult;
import com.meter.fieldwork.worksite.WorksiteService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
public class ExcelExportController {
  private final ExcelExportService exports;
  private final WorksiteService sites;

  public ExcelExportController(ExcelExportService exports, WorksiteService sites) {
    this.exports = exports;
    this.sites = sites;
  }

  @GetMapping("/api/exports/sites.xlsx")
  ResponseEntity<StreamingResponseBody> download(
      @RequestParam(required = false) String middleBlockId,
      @RequestParam(required = false) String smallBlockId) {
    return ResponseEntity.ok()
        .header("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
        .header("Content-Disposition", "attachment; filename=fieldwork.xlsx")
        .header("Cache-Control", "no-store")
        .body(out -> exports.write(out, middleBlockId, smallBlockId));
  }

  @GetMapping("/api/exports/sites")
  ApiResult<?> page(
      @ModelAttribute WorksiteService.Filter filter,
      @org.springframework.security.core.annotation.AuthenticationPrincipal
          com.meter.fieldwork.auth.SessionUser actor,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int pageSize) {
    return ApiResult.ok(sites.exportPage(filter, page, pageSize, actor.id()));
  }
}
