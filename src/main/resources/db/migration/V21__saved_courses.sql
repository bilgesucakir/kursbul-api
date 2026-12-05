-- V21: saved courses, "Kaydettiklerim" (docs 03, 07, 12, 17).
-- Runs in schema "kursbul" (Flyway default schema).
-- One row per (account, course): the account saved the course to apply later. Not an application and not part of Kurslarim.
-- The row goes with the account and with the course (both foreign keys cascade). The provider side only gets a count per
-- course (docs 22), never the accounts.

create table saved_course (
    account_id uuid        not null,
    course_id  uuid        not null,
    saved_at   timestamptz not null default now(),
    constraint pk_saved_course primary key (account_id, course_id),
    constraint fk_saved_course_account foreign key (account_id) references account (id) on delete cascade,
    constraint fk_saved_course_course foreign key (course_id) references course (id) on delete cascade
);
-- "My saved courses", newest first (the course id makes the order stable).
create index ix_saved_course_account_saved on saved_course (account_id, saved_at desc, course_id);
-- "How many accounts saved this course" (provider stats) and the cascade from a deleted course.
create index ix_saved_course_course on saved_course (course_id);
