-- V26: provider-side simplifications (owner decisions 2026-12-06; docs 02, 15, 16, 18, 19, 21, 23).
-- Runs in schema "kursbul" (Flyway default schema).
--   1. One shared read mark per provider on a conversation (replaces the per-manager marks on the provider side).
--   2. application.provider_seen_at: set the first time any manager opens the application ("new" = not yet seen).
--   3. The course discount (Indirim): type, value, optional end date. Display only, no payment.
--   4. Indexes for the provider list sorts and the discount filter.

-- 1. Conversations: the provider side has ONE read mark. Nobody is stored as "who read it".
--    Backfill: the latest mark any manager of the provider had on the thread. Then the managers' own rows go: after this
--    migration conversation_read_state holds the user's marks only (user side unchanged, per account).
alter table conversation add column provider_read_at timestamptz;

update conversation c
set provider_read_at = r.last_read
from (select crs.conversation_id, max(crs.last_read_at) as last_read
      from conversation_read_state crs
               join conversation cv on cv.id = crs.conversation_id
      where crs.account_id <> cv.user_account_id
      group by crs.conversation_id) r
where c.id = r.conversation_id;

delete from conversation_read_state crs
using conversation cv
where cv.id = crs.conversation_id
  and crs.account_id <> cv.user_account_id;

-- 2. Applications: the first time any manager of the provider opens one. Applications the provider already acted on
--    count as seen (first_response_at); the rest stay new.
alter table application add column provider_seen_at timestamptz;
update application set provider_seen_at = first_response_at where first_response_at is not null;

-- 3. The course discount. discount_type and discount_value are both set or both empty; the end date needs a discount;
--    no discount on a free course; percent 1 to 99; an amount above 0 and below the price. The service gives the
--    400 codes (INVALID_DISCOUNT, DISCOUNT_INCONSISTENT, DISCOUNT_ON_FREE_COURSE); these are the safety net.
alter table course
    add column discount_type    varchar(20),
    add column discount_value   numeric(10, 2),
    add column discount_ends_at date;

alter table course add constraint ck_course_discount_type check (discount_type is null or discount_type in ('PERCENT', 'AMOUNT'));
alter table course add constraint ck_course_discount_pair check ((discount_type is null) = (discount_value is null));
alter table course add constraint ck_course_discount_ends check (discount_type is not null or discount_ends_at is null);
alter table course add constraint ck_course_discount_not_free check (not is_free or discount_type is null);
alter table course add constraint ck_course_discount_percent check (discount_type is distinct from 'PERCENT' or (discount_value >= 1 and discount_value <= 99));
alter table course add constraint ck_course_discount_amount check (discount_type is distinct from 'AMOUNT' or (discount_value > 0 and discount_value < price_amount));

-- 4. Indexes.
-- Provider course list: name sort (Turkish folded, like the public provider search) next to the updated_at index of V10.
create index ix_course_provider_name_fold on course (provider_id, fold_tr(name), id);
-- The search filter discounted=true reads published courses with a discount.
create index ix_course_published_discounted on course (id) where status = 'PUBLISHED' and discount_type is not null;
-- Provider application list: the "new" filter and the name sort inside a course. The conversation list sorts (newest, oldest) read
-- ix_conversation_provider_activity (V15) in both directions; the name sort of a provider's few threads needs no index.
create index ix_application_unseen on application (course_id) where provider_seen_at is null;
create index ix_application_course_name_fold on application (course_id, fold_tr(applicant_first_name), fold_tr(applicant_last_name));
