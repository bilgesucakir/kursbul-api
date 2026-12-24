-- V39: the weekly "new courses in your interested branches" digest (NEW_COURSE_MATCH, doc 06, doc 20).
-- Runs in schema "kursbul" (Flyway default schema).

-- Idempotency of the weekly digest job: one row per account and week (the Monday the run belongs to, Turkish calendar). The job inserts the row
-- (ignoring a conflict) in the same transaction as the in-app notification, so a second run or a second instance never sends the same week twice.
-- Only the count is stored: no course, no branch, no place.
create table course_match_digest_sent (
    account_id   uuid        not null,
    week_start   date        not null,
    course_count integer     not null,
    sent_at      timestamptz not null,
    constraint pk_course_match_digest_sent primary key (account_id, week_start),
    constraint fk_course_match_digest_sent_account foreign key (account_id) references account (id) on delete cascade,
    constraint ck_course_match_digest_sent_count check (course_count > 0)
);

-- The job starts from the accounts that switched the digest on (NEW_COURSE_MATCH on PUSH).
create index ix_notification_preference_course_match on notification_preference (account_id)
    where notification_type = 'NEW_COURSE_MATCH' and channel = 'PUSH' and enabled;
