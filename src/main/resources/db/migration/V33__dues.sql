-- V33: dues, Aidat takibi (club management step M4, docs 29 and 33).
-- Runs in schema "kursbul" (Flyway default schema).

-- 1. The personal price of an enrolment (Q-R): null = follow the course's regular price. Above 0, at most 1 000 000, 2 decimals.
alter table course_enrolment add column personal_amount numeric(10, 2);
alter table course_enrolment add constraint ck_course_enrolment_personal_amount
    check (personal_amount is null or (personal_amount > 0 and personal_amount <= 1000000));

-- 2. One record = "this student paid this period of this course" (Kursbul only records, Q-C, Q-K). billing_period is the course's billing
-- period at record time (a snapshot: a later change of the course does not touch old records). period_start is normalised by the
-- service: MONTHLY the first day of the month, YEARLY the first day of the month the 12 month period starts, PER_TERM the start date the kurum
-- picks, PER_SESSION the lesson date, ONE_TIME the fixed date 2000-01-01 (the API shows it as no period). prefill_amount is the amount the
-- form was pre-filled with (personal price, else the regular price) when the record was made; different_amount_entered = amount <> prefill,
-- always computed by the server. status RECORDED or CANCELLED: a record is never deleted by the kurum, it is cancelled with a reason.
create table dues_payment (
    id                      uuid          not null,
    course_id               uuid          not null,
    student_id              uuid          not null,
    billing_period          varchar(20)   not null,
    period_start            date          not null,
    period_label            varchar(60),
    amount                  numeric(10, 2) not null,
    prefill_amount          numeric(10, 2) not null,
    different_amount_entered boolean      not null,
    paid_on                 date          not null,
    note                    varchar(500),
    status                  varchar(20)   not null default 'RECORDED',
    cancel_reason           varchar(500),
    cancelled_at            timestamptz,
    cancelled_by            uuid,
    recorded_by             uuid,
    updated_by              uuid,
    created_at              timestamptz   not null default now(),
    updated_at              timestamptz   not null default now(),
    version                 integer       not null default 0,
    constraint pk_dues_payment primary key (id),
    constraint fk_dues_payment_course foreign key (course_id) references course (id) on delete cascade,
    constraint fk_dues_payment_student foreign key (student_id) references student (id) on delete cascade,
    constraint fk_dues_payment_recorded_by foreign key (recorded_by) references account (id) on delete set null,
    constraint fk_dues_payment_updated_by foreign key (updated_by) references account (id) on delete set null,
    constraint fk_dues_payment_cancelled_by foreign key (cancelled_by) references account (id) on delete set null,
    constraint ck_dues_payment_billing_period check (billing_period in ('ONE_TIME', 'MONTHLY', 'PER_TERM', 'YEARLY', 'PER_SESSION')),
    constraint ck_dues_payment_status check (status in ('RECORDED', 'CANCELLED')),
    constraint ck_dues_payment_amount check (amount > 0 and amount <= 1000000 and prefill_amount > 0 and prefill_amount <= 1000000),
    constraint ck_dues_payment_cancelled check ((status = 'CANCELLED') = (cancelled_at is not null and cancel_reason is not null))
);
-- One non-cancelled record per student, course, billing period and period start. A cancelled record leaves the index, so the period can be
-- recorded again. (Overlapping yearly periods are refused by the service.)
create unique index uq_dues_payment_period on dues_payment (student_id, course_id, billing_period, period_start) where status = 'RECORDED';
-- "The records of a course for a period" and the provider totals (through the course).
create index ix_dues_payment_course_period on dues_payment (course_id, billing_period, period_start);
create index ix_dues_payment_course_paid_on on dues_payment (course_id, paid_on);
-- A student's history across courses, "download my data" and the cascade of a deleted student.
create index ix_dues_payment_student on dues_payment (student_id, period_start desc);
create index ix_dues_payment_recorded_by on dues_payment (recorded_by) where recorded_by is not null;
create index ix_dues_payment_updated_by on dues_payment (updated_by) where updated_by is not null;
create index ix_dues_payment_cancelled_by on dues_payment (cancelled_by) where cancelled_by is not null;

-- 3. The entitlement DUES (doc 29 section 9, doc 27): on for PRO, FREE_PERIOD and DEFAULT, off for STARTER.
alter table plan_entitlement drop constraint ck_plan_entitlement_feature_key;
alter table plan_entitlement add constraint ck_plan_entitlement_feature_key check (feature_key in
    ('MAX_COURSES', 'MAX_MANAGERS', 'MAX_LOCATIONS', 'STATS_FUNNEL', 'STATS_DEMAND_INSIGHTS', 'EXPORT_EXCEL',
     'REPORT_PDF', 'COURSE_SPACE_EVENTS', 'CHAT', 'FEATURED_PLACEMENT', 'STUDENT_MANAGEMENT', 'ATTENDANCE', 'DUES'));

insert into plan_entitlement (plan_id, feature_key, enabled, limit_value)
select p.id, 'DUES', (p.code <> 'STARTER'), null
from plan p
where p.code in ('DEFAULT', 'PRO', 'FREE_PERIOD', 'STARTER')
on conflict (plan_id, feature_key) do nothing;
