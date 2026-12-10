package com.meter.fieldwork.worksite;

import com.meter.fieldwork.global.ApiResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
class MapGradeController {
  private final MapGradeService grades;

  MapGradeController(MapGradeService grades) {
    this.grades = grades;
  }

  record Check(@NotNull Boolean checked) {}

  @PutMapping("/api/sites/{id}/map-grade-three-check")
  ApiResult<?> check(@PathVariable long id, @Valid @RequestBody Check body) {
    grades.setChecked(id, body.checked());
    return ApiResult.ok(Map.of("checked", body.checked()));
  }

  @PostMapping(value = "/api/admin/map-grade-three", consumes = "multipart/form-data")
  ApiResult<?> replaceGradeThree(@RequestParam MultipartFile file) throws IOException {
    try (var input = file.getInputStream()) {
      return ApiResult.ok(grades.replace(input));
    }
  }
}
