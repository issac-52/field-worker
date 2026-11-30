ALTER TABLE worksites DROP CONSTRAINT worksites_special_condition_check;
ALTER TABLE worksites ADD CONSTRAINT worksites_special_condition_check
  CHECK (special_condition IN ('NONE', 'HOPE', 'LOCATION_UNKNOWN', 'STACKED', 'DISPLAY_FAULT', 'SURVEY_EXCLUDED', 'OTHER'));
