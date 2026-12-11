create table field_revisits (
    site_id bigint primary key references worksites(id) on delete cascade,
    reason varchar(1000) not null,
    checked boolean not null default false
);
