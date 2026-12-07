-- V30: course join codes and pending joins (club management step M6, docs 29 section 7.2 and 31).
-- Runs in schema "kursbul" (Flyway default schema).

-- 1. One join code per course (decision Q-O). The code is kept as plain text on purpose: the kurum sees it again on the course page
-- (an invitation token is shown once and only its hash is kept; this code is shown every time, and a leaked code only produces pending
-- joins that a kurum member can reject). 8 characters from an alphabet without look-alikes (no 0, O, 1, I, L), unique over all courses.
-- A renewal replaces the code in the same row, so the old code stops working at once. The kurum sets expires_at (required).
create table course_join_code (
    id         uuid        not null,
    course_id  uuid        not null,
    code       varchar(8)  not null,
    expires_at timestamptz not null,
    enabled    boolean     not null default true,
    created_by uuid,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint pk_course_join_code primary key (id),
    constraint uq_course_join_code_course unique (course_id),
    constraint uq_course_join_code_code unique (code),
    constraint fk_course_join_code_course foreign key (course_id) references course (id) on delete cascade,
    constraint fk_course_join_code_created_by foreign key (created_by) references account (id) on delete set null,
    constraint ck_course_join_code_code check (code ~ '^[A-HJKMNP-Z2-9]{8}$')
);
create index ix_course_join_code_created_by on course_join_code (created_by) where created_by is not null;

-- 2. A pending join: an account asks to join a course with the code, for one student (the data entered). No health data, no notes.
-- The consent versions are kept on the row (the privacy notice, and the guardian declaration for a student under 18).
-- student_id is set when the kurum accepts (the matched or the new student); it is set null if that student is deleted.
-- Deleting the account or the course deletes the join (KVKK, doc 07).
create table course_join (
    id                    uuid         not null,
    course_id             uuid         not null,
    account_id            uuid         not null,
    status                varchar(20)  not null default 'PENDING',
    student_first_name    varchar(100) not null,
    student_last_name     varchar(100) not null,
    student_birth_date    date         not null,
    student_gender        varchar(30),
    student_grade         smallint,
    guardian_first_name   varchar(100),
    guardian_last_name    varchar(100),
    guardian_phone        varchar(20),
    guardian_relationship varchar(30),
    privacy_notice_version varchar(20) not null,
    guardian_version      varchar(20),
    guardian_consent_at   timestamptz,
    student_id            uuid,
    reject_reason         varchar(500),
    decided_by            uuid,
    decided_at            timestamptz,
    created_at            timestamptz  not null default now(),
    updated_at            timestamptz  not null default now(),
    version               integer      not null default 0,
    constraint pk_course_join primary key (id),
    constraint fk_course_join_course foreign key (course_id) references course (id) on delete cascade,
    constraint fk_course_join_account foreign key (account_id) references account (id) on delete cascade,
    constraint fk_course_join_student foreign key (student_id) references student (id) on delete set null,
    constraint fk_course_join_decided_by foreign key (decided_by) references account (id) on delete set null,
    constraint ck_course_join_status check (status in ('PENDING', 'ACCEPTED', 'REJECTED', 'WITHDRAWN', 'EXPIRED')),
    constraint ck_course_join_gender check (student_gender is null or student_gender in ('MALE', 'FEMALE')),
    constraint ck_course_join_grade check (student_grade is null or student_grade between 1 and 13),
    constraint ck_course_join_guardian_relationship check (guardian_relationship is null or guardian_relationship in
        ('MOTHER', 'FATHER', 'LEGAL_GUARDIAN'))
);
-- One open (PENDING) join per student (same account, folded names, birth date) and course; the service checks first, this is the last guard.
create unique index uq_course_join_pending on course_join
    (course_id, account_id, fold_tr(student_first_name), fold_tr(student_last_name), student_birth_date) where status = 'PENDING';
-- The kurum list (per course and status, newest first) and the badge count.
create index ix_course_join_course_status on course_join (course_id, status, created_at desc, id desc);
-- The user's own list, and the daily limit.
create index ix_course_join_account on course_join (account_id, created_at desc, id desc);
-- The expiry job and the clean-up of old ended joins.
create index ix_course_join_pending_created on course_join (created_at) where status = 'PENDING';
create index ix_course_join_student on course_join (student_id) where student_id is not null;
create index ix_course_join_decided_by on course_join (decided_by) where decided_by is not null;
