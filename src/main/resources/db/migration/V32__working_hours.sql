-- V32: structured working hours of a provider (docs 12, 15, 18).
-- Runs in schema "kursbul" (Flyway default schema).
-- Owner decision 2026-12-07: one entry for each of the 7 days (open or closed, one time range when open) and one flag for public holidays.
-- Existing providers get no rows (= hours not set yet); their free text stays in provider.working_hours_text, which is the optional note from now on.

-- 1. One row per day of the week. day_of_week: 1 = Monday ... 7 = Sunday (ISO). A provider has either no rows or all seven (the service writes them together).
create table provider_working_day (
    provider_id uuid     not null,
    day_of_week smallint not null,
    is_open     boolean  not null,
    opens_at    time,
    closes_at   time,
    constraint pk_provider_working_day primary key (provider_id, day_of_week),
    constraint fk_provider_working_day_provider foreign key (provider_id) references provider (id) on delete cascade,
    constraint ck_provider_working_day_dow check (day_of_week between 1 and 7),
    constraint ck_provider_working_day_times check (
        (is_open and opens_at is not null and closes_at is not null and closes_at > opens_at)
        or (not is_open and opens_at is null and closes_at is null))
);

-- 2. Public holidays (resmi tatiller): true = closed, false = open, null = not set (no hours set).
alter table provider add column public_holidays_closed boolean;
