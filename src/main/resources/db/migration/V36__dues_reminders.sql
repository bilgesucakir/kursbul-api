-- V36: monthly aidat payment reminders (doc 33 section 17).
-- Runs in schema "kursbul" (Flyway default schema).

-- 1. The payment period of a MONTHLY course, as days of the month ("her ayin 1-5'i arasi"). Both null = reminders are off. A day past the last day of
-- a month means that month's last day (the service clamps). The service clears both when the billing period leaves MONTHLY or the course becomes free.
alter table course add column dues_reminder_start_day smallint;
alter table course add column dues_reminder_end_day smallint;
alter table course add constraint ck_course_dues_reminder_days check (
    (dues_reminder_start_day is null and dues_reminder_end_day is null)
    or (dues_reminder_start_day is not null and dues_reminder_end_day is not null
        and dues_reminder_start_day >= 1 and dues_reminder_start_day <= dues_reminder_end_day and dues_reminder_end_day <= 31));
-- The daily job reads only the courses that have reminders.
create index ix_course_dues_reminder on course (id) where dues_reminder_start_day is not null;

-- 2. Idempotency of the reminder job: one row per enrolment, month and kind. The job inserts the row (ignoring a conflict) before it sends, so a second run
-- or a second instance never sends the same reminder again. No address and no name is stored.
create table dues_reminder_sent (
    enrolment_id uuid         not null,
    period_start date         not null,
    kind         varchar(10)  not null,
    sent_at      timestamptz  not null,
    constraint pk_dues_reminder_sent primary key (enrolment_id, period_start, kind),
    constraint fk_dues_reminder_sent_enrolment foreign key (enrolment_id) references course_enrolment (id) on delete cascade,
    constraint ck_dues_reminder_sent_kind check (kind in ('FIRST', 'LAST'))
);

-- 3. The notification type DUES_REMINDER (the in-app list and the per-channel switches).
alter table notification drop constraint ck_notification_type;
alter table notification add constraint ck_notification_type check (type in
    ('APPLICATION_STATUS', 'NEW_APPLICATION', 'TRYOUT_INVITE', 'NEW_MESSAGE', 'NEW_ANNOUNCEMENT',
     'NEW_EVENT', 'NEW_COURSE_MATCH', 'DUES_REMINDER'));
alter table notification_preference drop constraint ck_notification_preference_type;
alter table notification_preference add constraint ck_notification_preference_type check (notification_type in
    ('APPLICATION_STATUS', 'NEW_APPLICATION', 'TRYOUT_INVITE', 'NEW_MESSAGE', 'NEW_ANNOUNCEMENT',
     'NEW_EVENT', 'NEW_COURSE_MATCH', 'DUES_REMINDER'));
