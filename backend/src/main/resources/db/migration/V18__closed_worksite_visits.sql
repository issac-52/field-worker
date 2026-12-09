ALTER TABLE worksites DROP CONSTRAINT worksites_special_condition_check;
ALTER TABLE worksites ADD CONSTRAINT worksites_special_condition_check
    CHECK (special_condition IN ('NONE', 'HOPE', 'HOPE_REVISIT', 'LOCATION_UNKNOWN',
        'STACKED', 'DISPLAY_FAULT', 'SURVEY_EXCLUDED', 'OTHER'));
ALTER TABLE worksite_edits ADD COLUMN closed_visit boolean NOT NULL DEFAULT false;
