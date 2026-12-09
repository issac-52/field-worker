package com.meter.fieldwork.worksite;

public enum SpecialCondition {
  NONE("해당 없음"),
  HOPE("호폐"),
  HOPE_REVISIT("호폐 재방문"),
  LOCATION_UNKNOWN("위치불명"),
  STACKED("적재"),
  DISPLAY_FAULT("표시부불량"),
  SURVEY_EXCLUDED("조사제외"),
  OTHER("기타");
  public final String label;

  public String displayText(String description) {
    if (this == NONE) return "";
    if (this == OTHER && description != null && !description.isBlank()) return description.strip();
    return label;
  }

  SpecialCondition(String label) {
    this.label = label;
  }
}
