-- The free month belongs to a plan (owner 2026-12-23, doc 27): a kurum is on STARTER or PRO, and either plan can be in its free
-- month. The month is the store's free trial (App Store introductory offer / Google Play free trial) of the plan bought, so it is a
-- flag on the membership, not a plan. No automatic free month at creation any more: before a purchase the kurum prepares drafts.

-- 1. The running store period is the free trial of its plan.
alter table provider_membership add column free_trial boolean not null default false;
comment on column provider_membership.free_trial is 'The current store period is the free trial of the plan (no payment yet). Set from the newest signed transaction.';

-- 2. FREE_PERIOD is no longer a plan. Nothing references it (the old free month was computed from provider.created_at, never stored);
--    it is switched off rather than deleted so old exports and the admin history still read.
update plan set active = false where code = 'FREE_PERIOD';
