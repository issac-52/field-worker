package com.meter.fieldwork.worksite;

import com.meter.fieldwork.global.ApiException;
import com.meter.fieldwork.global.ApiResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
class FieldRevisitController {
  private final FieldRevisitService revisits;

  FieldRevisitController(FieldRevisitService revisits) {
    this.revisits = revisits;
  }

  @PostMapping(value = "/api/admin/field-revisits", consumes = "multipart/form-data")
  ApiResult<?> replace(@RequestParam MultipartFile file) throws IOException {
    if (file.isEmpty() || file.getSize() > 5 * 1024 * 1024)
      throw new ApiException(400, "INVALID_REVISIT_WORKBOOK", "5MB 이하의 재방문 XLSX를 선택하세요.");
    try (var input = file.getInputStream()) {
      return ApiResult.ok(revisits.replace(input));
    }
  }

  record Check(@NotNull Boolean checked) {}

  @PutMapping("/api/sites/{id}/field-revisit-check")
  ApiResult<?> check(@PathVariable long id, @Valid @RequestBody Check body) {
    revisits.setChecked(id, body.checked());
    return ApiResult.ok(Map.of("checked", body.checked()));
  }
}
