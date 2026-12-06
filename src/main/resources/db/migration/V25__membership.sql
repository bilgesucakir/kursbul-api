-- V25: provider membership (API step 10, docs 08, 09 Q52-Q59, 12 section 12, 27).
-- Runs in schema "kursbul" (Flyway default schema).

-- 1. More entitlement keys: MAX_LOCATIONS and FEATURED_PLACEMENT (nothing uses the second one yet).
alter table plan_entitlement drop constraint ck_plan_entitlement_feature_key;
alter table plan_entitlement add constraint ck_plan_entitlement_feature_key check (feature_key in
    ('MAX_COURSES', 'MAX_MANAGERS', 'MAX_LOCATIONS', 'STATS_FUNNEL', 'STATS_DEMAND_INSIGHTS', 'EXPORT_EXCEL',
     'REPORT_PDF', 'COURSE_SPACE_EVENTS', 'CHAT', 'FEATURED_PLACEMENT'));

-- 2. The DEFAULT plan (V9) also gets the two new keys, everything on and unlimited, as before.
insert into plan_entitlement (plan_id, feature_key, enabled, limit_value)
select p.id, f.feature_key, true, null
from plan p
cross join (values ('MAX_LOCATIONS'), ('FEATURED_PLACEMENT')) as f (feature_key)
where p.code = 'DEFAULT'
on conflict (plan_id, feature_key) do nothing;

-- 3. The three plans of the membership model (Q53, Q59): STARTER, PRO and FREE_PERIOD (the free month, same as PRO).
-- PLACEHOLDER VALUES until Q54 (the numbers) is decided. They come from the Q53 draft and can be changed by data only:
-- update plan_entitlement set limit_value = ..., enabled = ... where plan_id = (select id from plan where code = '...') and feature_key = '...'.
-- limit_value null = unlimited. Prices are not stored here (the stores own them).
insert into plan (id, code, name, active) values
    (gen_random_uuid(), 'STARTER', 'Başlangıç', true),
    (gen_random_uuid(), 'PRO', 'Profesyonel', true),
    (gen_random_uuid(), 'FREE_PERIOD', 'Ücretsiz dönem', true)
on conflict (code) do nothing;

-- PRO and FREE_PERIOD: every feature on, unlimited courses and locations, MAX_MANAGERS 10 (placeholder; decided 2026-12-06: more than one manager, number open).
insert into plan_entitlement (plan_id, feature_key, enabled, limit_value)
select p.id, f.feature_key, true, case when f.feature_key = 'MAX_MANAGERS' then 10 else null end
from plan p
cross join (values ('MAX_COURSES'), ('MAX_MANAGERS'), ('MAX_LOCATIONS'), ('STATS_FUNNEL'), ('STATS_DEMAND_INSIGHTS'),
                   ('EXPORT_EXCEL'), ('REPORT_PDF'), ('COURSE_SPACE_EVENTS'), ('CHAT'), ('FEATURED_PLACEMENT')) as f (feature_key)
where p.code in ('PRO', 'FREE_PERIOD')
on conflict (plan_id, feature_key) do nothing;

-- STARTER (owner decisions 2026-12-06, Q54 partly): MAX_COURSES 10, MAX_MANAGERS 1 (owner only, no invitations), MAX_LOCATIONS 2,
-- no stats (funnel, demand insights and the PDF report off), no course-space events, Excel export on. PRO: courses and locations unlimited.
-- Still placeholders: FEATURED_PLACEMENT (off for STARTER), MAX_MANAGERS 10 for PRO.
-- Prices (250 TL / 500 TL a month) live in the stores, not here.
insert into plan_entitlement (plan_id, feature_key, enabled, limit_value)
select p.id, v.feature_key, v.enabled, v.limit_value
from plan p
cross join (values
    ('MAX_COURSES', true, 10),
    ('MAX_MANAGERS', true, 1),
    ('MAX_LOCATIONS', true, 2),
    ('COURSE_SPACE_EVENTS', false, null),
    ('CHAT', true, null),
    ('STATS_FUNNEL', false, null),
    ('STATS_DEMAND_INSIGHTS', false, null),
    ('EXPORT_EXCEL', true, null),
    ('REPORT_PDF', false, null),
    ('FEATURED_PLACEMENT', false, null)) as v (feature_key, enabled, limit_value)
where p.code = 'STARTER'
on conflict (plan_id, feature_key) do nothing;

-- 4. The memberships bought in a store. The free period is NOT a row (provider.created_at + kursbul.membership.free-period).
-- status: ACTIVE (paid until expires_at), GRACE (payment failed, access until grace_expires_at), EXPIRED, REVOKED
-- (refund, revoke, or the payer left the provider: Q58). purchased_by_account_id is the payer (Q58), set when the owner
-- attaches the purchase in the app; it is never shown to staff. One original transaction belongs to one provider.
create table provider_membership (
    id                            uuid         not null,
    provider_id                   uuid         not null,
    plan_id                       uuid         not null,
    source                        varchar(20)  not null,
    status                        varchar(20)  not null,
    purchased_by_account_id       uuid,
    store_original_transaction_id varchar(100) not null,
    store_product_id              varchar(100) not null,
    starts_at                     timestamptz  not null,
    expires_at                    timestamptz  not null,
    grace_expires_at              timestamptz,
    auto_renew                    boolean      not null default true,
    last_signed_at                timestamptz,
    created_at                    timestamptz  not null default now(),
    updated_at                    timestamptz  not null default now(),
    constraint pk_provider_membership primary key (id),
    constraint fk_provider_membership_provider foreign key (provider_id) references provider (id) on delete cascade,
    constraint fk_provider_membership_plan foreign key (plan_id) references plan (id),
    constraint fk_provider_membership_payer foreign key (purchased_by_account_id) references account (id) on delete set null,
    constraint uq_provider_membership_transaction unique (source, store_original_transaction_id),
    constraint ck_provider_membership_source check (source in ('APP_STORE', 'GOOGLE_PLAY')),
    constraint ck_provider_membership_status check (status in ('ACTIVE', 'GRACE', 'EXPIRED', 'REVOKED'))
);
create index ix_provider_membership_provider on provider_membership (provider_id, status);
create index ix_provider_membership_payer on provider_membership (purchased_by_account_id) where purchased_by_account_id is not null;
create index ix_provider_membership_plan on provider_membership (plan_id);

-- 5. Store notifications already processed (idempotency: the stores send the same notification more than once).
-- Only the id, the type and the result are kept, never the signed payload.
create table store_notification (
    id                uuid         not null,
    source            varchar(20)  not null,
    notification_uuid varchar(64)  not null,
    notification_type varchar(40)  not null,
    subtype           varchar(40),
    received_at       timestamptz  not null default now(),
    result            varchar(40)  not null,
    constraint pk_store_notification primary key (id),
    constraint uq_store_notification unique (source, notification_uuid),
    constraint ck_store_notification_source check (source in ('APP_STORE', 'GOOGLE_PLAY'))
);
create index ix_store_notification_received on store_notification (received_at);
