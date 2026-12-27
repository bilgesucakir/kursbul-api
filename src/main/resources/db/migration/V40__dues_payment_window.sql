-- V40: the payment dates of a one-time course (doc 33 section 18).
-- Runs in schema "kursbul" (Flyway default schema).

-- The days in which the one-time fee is expected, first and last day included. Both null = no dates set. The service clears both when the billing
-- period leaves ONE_TIME or the course becomes free.
alter table course add column dues_window_start date;
alter table course add column dues_window_end date;
alter table course add constraint ck_course_dues_window check (
    (dues_window_start is null and dues_window_end is null)
    or (dues_window_start is not null and dues_window_end is not null and dues_window_start <= dues_window_end));
