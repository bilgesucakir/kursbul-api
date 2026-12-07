-- V31: attendance, Yoklama (club management step M3, docs 29 and 32).
-- Runs in schema "kursbul" (Flyway default schema).

-- 1. One yoklama = one course at one date and time (picked by the kurum, kept to the second; the service cuts the fraction). Two lessons
-- on one day are two yoklamas, so the pair (course, held_at) is unique (Q-Q). created_by / updated_by: the manager accounts (set null when
-- the account goes). Deleting the course (or the provider) deletes the yoklamas.
create table attendance_session (
    id         uuid        not null,
    course_id  uuid        not null,
    held_at    timestamptz not null,
    created_by uuid,
    updated_by uuid,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    version    integer     not null default 0,
    constraint pk_attendance_session primary key (id),
    constraint fk_attendance_session_course foreign key (course_id) references course (id) on delete cascade,
    constraint fk_attendance_session_created_by foreign key (created_by) references account (id) on delete set null,
    constraint fk_attendance_session_updated_by foreign key (updated_by) references account (id) on delete set null,
    constraint uq_attendance_session_course_held_at unique (course_id, held_at)
);
-- The list of one course, newest first, and the export range, both through (course_id, held_at): the unique index above serves them
-- (a btree is read backwards for "newest first"). The second index is for the clean-up of the account links.
create index ix_attendance_session_created_by on attendance_session (created_by) where created_by is not null;
create index ix_attendance_session_updated_by on attendance_session (updated_by) where updated_by is not null;

-- 2. One row per student of a yoklama: came (present) or not, with an optional note (the kurum's own text, up to 500 characters).
create table attendance_entry (
    session_id uuid         not null,
    student_id uuid         not null,
    present    boolean      not null,
    note       varchar(500),
    constraint pk_attendance_entry primary key (session_id, student_id),
    constraint fk_attendance_entry_session foreign key (session_id) references attendance_session (id) on delete cascade,
    constraint fk_attendance_entry_student foreign key (student_id) references student (id) on delete cascade
);
-- "All yoklama of one student" (download my data of a linked account, a student's attendance) and the cascade of a deleted student.
create index ix_attendance_entry_student on attendance_entry (student_id);

-- 3. The entitlement ATTENDANCE (doc 29 section 9, doc 27): on for PRO, FREE_PERIOD and DEFAULT, off for STARTER.
alter table plan_entitlement drop constraint ck_plan_entitlement_feature_key;
alter table plan_entitlement add constraint ck_plan_entitlement_feature_key check (feature_key in
    ('MAX_COURSES', 'MAX_MANAGERS', 'MAX_LOCATIONS', 'STATS_FUNNEL', 'STATS_DEMAND_INSIGHTS', 'EXPORT_EXCEL',
     'REPORT_PDF', 'COURSE_SPACE_EVENTS', 'CHAT', 'FEATURED_PLACEMENT', 'STUDENT_MANAGEMENT', 'ATTENDANCE'));

insert into plan_entitlement (plan_id, feature_key, enabled, limit_value)
select p.id, 'ATTENDANCE', (p.code <> 'STARTER'), null
from plan p
where p.code in ('DEFAULT', 'PRO', 'FREE_PERIOD', 'STARTER')
on conflict (plan_id, feature_key) do nothing;
