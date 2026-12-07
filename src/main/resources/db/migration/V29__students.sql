-- V29: students and enrolments (club management step M1, docs 29 and 30).
-- Runs in schema "kursbul" (Flyway default schema).

-- 1. The student of a provider (one record per person per kurum). applied_via_app is true ONLY for a student created from an
-- accepted application (source APPLICATION); a student added by hand (MANUAL) or later through a join code (JOIN_CODE, M6, nothing
-- sets it yet) is false. The pair can never change (the service has no way to write it; the check keeps the two in step).
-- No health data here (doc 29 Q-F). linked_account_id: the Kursbul account that sees this student, one account per student (Q-N).
create table student (
    id                    uuid         not null,
    provider_id           uuid         not null,
    first_name            varchar(100) not null,
    last_name             varchar(100) not null,
    birth_date            date         not null,
    gender                varchar(30),
    school_grade          smallint,
    guardian_first_name   varchar(100),
    guardian_last_name    varchar(100),
    guardian_phone        varchar(20),
    guardian_email        varchar(254),
    guardian_relationship varchar(30),
    student_phone         varchar(20),
    student_email         varchar(254),
    note                  varchar(1000),
    status                varchar(20)  not null default 'ACTIVE',
    applied_via_app       boolean      not null,
    source                varchar(20)  not null,
    linked_account_id     uuid,
    created_by            uuid,
    created_at            timestamptz  not null default now(),
    updated_at            timestamptz  not null default now(),
    version               integer      not null default 0,
    constraint pk_student primary key (id),
    constraint fk_student_provider foreign key (provider_id) references provider (id) on delete cascade,
    constraint fk_student_linked_account foreign key (linked_account_id) references account (id) on delete set null,
    constraint fk_student_created_by foreign key (created_by) references account (id) on delete set null,
    constraint ck_student_gender check (gender is null or gender in ('MALE', 'FEMALE')),
    constraint ck_student_school_grade check (school_grade is null or school_grade between 1 and 13),
    constraint ck_student_guardian_relationship check (guardian_relationship is null or guardian_relationship in
        ('MOTHER', 'FATHER', 'LEGAL_GUARDIAN')),
    constraint ck_student_status check (status in ('ACTIVE', 'PASSIVE')),
    constraint ck_student_source check (source in ('APPLICATION', 'MANUAL', 'JOIN_CODE')),
    constraint ck_student_applied_via_app check (applied_via_app = (source = 'APPLICATION'))
);
create index ix_student_provider_created on student (provider_id, created_at desc, id desc);
create index ix_student_provider_status on student (provider_id, status);
create index ix_student_provider_name on student (provider_id, fold_tr(last_name), fold_tr(first_name));
-- The lookup of "find or create the student of this account" (accepting an application).
create index ix_student_linked_account on student (linked_account_id, provider_id) where linked_account_id is not null;
create index ix_student_created_by on student (created_by) where created_by is not null;

-- 2. A student in a course. end_date null = still enrolled. first_dues_period_start is for the dues step (M4): the first period
-- the kurum wants to see "not recorded" for.
create table course_enrolment (
    id                     uuid        not null,
    course_id              uuid        not null,
    student_id             uuid        not null,
    start_date             date        not null,
    end_date               date,
    source                 varchar(20) not null,
    application_id         uuid,
    first_dues_period_start date,
    created_at             timestamptz not null default now(),
    constraint pk_course_enrolment primary key (id),
    constraint fk_course_enrolment_course foreign key (course_id) references course (id) on delete cascade,
    constraint fk_course_enrolment_student foreign key (student_id) references student (id) on delete cascade,
    constraint fk_course_enrolment_application foreign key (application_id) references application (id) on delete set null,
    constraint ck_course_enrolment_source check (source in ('APPLICATION', 'MANUAL', 'JOIN_CODE')),
    constraint ck_course_enrolment_dates check (end_date is null or end_date >= start_date)
);
-- At most one open enrolment per course and student.
create unique index uq_course_enrolment_open on course_enrolment (course_id, student_id) where end_date is null;
create index ix_course_enrolment_student on course_enrolment (student_id, start_date desc);
create index ix_course_enrolment_application on course_enrolment (application_id) where application_id is not null;

-- 3. The entitlement STUDENT_MANAGEMENT (doc 29 section 9, doc 27): on for PRO, FREE_PERIOD and DEFAULT, off for STARTER.
alter table plan_entitlement drop constraint ck_plan_entitlement_feature_key;
alter table plan_entitlement add constraint ck_plan_entitlement_feature_key check (feature_key in
    ('MAX_COURSES', 'MAX_MANAGERS', 'MAX_LOCATIONS', 'STATS_FUNNEL', 'STATS_DEMAND_INSIGHTS', 'EXPORT_EXCEL',
     'REPORT_PDF', 'COURSE_SPACE_EVENTS', 'CHAT', 'FEATURED_PLACEMENT', 'STUDENT_MANAGEMENT'));

insert into plan_entitlement (plan_id, feature_key, enabled, limit_value)
select p.id, 'STUDENT_MANAGEMENT', (p.code <> 'STARTER'), null
from plan p
where p.code in ('DEFAULT', 'PRO', 'FREE_PERIOD', 'STARTER')
on conflict (plan_id, feature_key) do nothing;

-- 4. Backfill from the applications that exist today (the data is ready if a provider upgrades). One student per provider, account,
-- first name, last name (case and Turkish letters ignored, fold_tr) and birth date. Source: every ACCEPTED application, and the LEFT /
-- REMOVED ones that had been accepted (accepted_at, V15) whose course still exists. The student is ACTIVE when one of its
-- applications is ACCEPTED, else PASSIVE. The names, birth date, gender, grade and guardian are those of the preferred application
-- (an ACCEPTED one first, then the newest). The application notes are NOT copied (they may hold private text).
insert into student (id, provider_id, first_name, last_name, birth_date, gender, school_grade, guardian_first_name, guardian_last_name,
                     guardian_phone, guardian_relationship, student_phone, status, applied_via_app, source, linked_account_id,
                     created_at, updated_at, version)
select gen_random_uuid(), x.provider_id, x.applicant_first_name, x.applicant_last_name, x.applicant_birth_date, x.applicant_gender,
       x.applicant_grade, x.guardian_first_name, x.guardian_last_name, x.guardian_phone, x.guardian_relationship,
       case when date_part('year', age(x.applicant_birth_date)) >= 18 then x.applicant_phone end,
       case when x.any_accepted then 'ACTIVE' else 'PASSIVE' end, true, 'APPLICATION', x.account_id, x.first_at, now(), 0
from (
    select distinct on (c.provider_id, a.account_id, fold_tr(a.applicant_first_name), fold_tr(a.applicant_last_name), a.applicant_birth_date)
           c.provider_id, a.account_id, a.applicant_first_name, a.applicant_last_name, a.applicant_birth_date, a.applicant_gender,
           a.applicant_grade, a.applicant_phone, a.guardian_first_name, a.guardian_last_name, a.guardian_phone, a.guardian_relationship,
           bool_or(a.status = 'ACCEPTED') over w as any_accepted,
           min(coalesce(a.accepted_at, a.submitted_at)) over w as first_at
    from application a
    join course c on c.id = a.course_id
    where a.status = 'ACCEPTED' or (a.status in ('LEFT', 'REMOVED') and a.accepted_at is not null)
    window w as (partition by c.provider_id, a.account_id, fold_tr(a.applicant_first_name), fold_tr(a.applicant_last_name), a.applicant_birth_date)
    order by c.provider_id, a.account_id, fold_tr(a.applicant_first_name), fold_tr(a.applicant_last_name), a.applicant_birth_date,
             (a.status = 'ACCEPTED') desc, a.accepted_at desc nulls last, a.submitted_at desc
) x;

-- One enrolment per such application: open for ACCEPTED, ended for LEFT / REMOVED (end date = the day it ended: final_status_at,
-- else updated_at; never before the start date). Dates are Turkish calendar days.
insert into course_enrolment (id, course_id, student_id, start_date, end_date, source, application_id, created_at)
select gen_random_uuid(), a.course_id, s.id, d.start_date,
       case when a.status = 'ACCEPTED' then null
            else greatest(d.start_date, (coalesce(a.final_status_at, a.updated_at) at time zone 'Europe/Istanbul')::date) end,
       'APPLICATION', a.id, coalesce(a.accepted_at, a.submitted_at)
from application a
join course c on c.id = a.course_id
join student s on s.provider_id = c.provider_id
             and s.linked_account_id = a.account_id
             and fold_tr(s.first_name) = fold_tr(a.applicant_first_name)
             and fold_tr(s.last_name) = fold_tr(a.applicant_last_name)
             and s.birth_date = a.applicant_birth_date
             and s.source = 'APPLICATION'
cross join lateral (select (coalesce(a.accepted_at, a.submitted_at) at time zone 'Europe/Istanbul')::date as start_date) d
where a.status = 'ACCEPTED' or (a.status in ('LEFT', 'REMOVED') and a.accepted_at is not null);
