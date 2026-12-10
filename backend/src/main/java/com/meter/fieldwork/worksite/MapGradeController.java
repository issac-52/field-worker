package com.meter.fieldwork.worksite;

import com.meter.fieldwork.global.ApiResult;
import java.io.IOException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
class MapGradeController {
  private final MapGradeService grades;

  MapGradeController(MapGradeService grades) {
    this.grades = grades;
  }

  @PostMapping(value = "/api/admin/map-grade-three", consumes = "multipart/form-data")
  ApiResult<?> replaceGradeThree(@RequestParam MultipartFile file) throws IOException {
    try (var input = file.getInputStream()) {
      return ApiResult.ok(grades.replace(input));
    }
  }
}
