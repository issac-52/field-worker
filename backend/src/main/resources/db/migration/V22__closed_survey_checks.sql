create table closed_survey_checks (
    site_id bigint primary key references worksites(id) on delete cascade,
    checked_by bigint not null references users(id),
    checked_at timestamptz not null default now()
);
