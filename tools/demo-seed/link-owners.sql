-- Kursbul demo data: LINK OWNERS. Makes three real, already registered accounts the OWNER of the three demo providers.
-- TEST database only, run by hand, after seed.sql. The runner replaces the three placeholder tokens at the ends of the
-- lines below with quoted email literals (flags --owner1 --owner2 --owner3):
--   owner 1 = Kadıköy Voleybol Kulübü, owner 2 = Çankaya Sanat ve Müzik Atölyesi, owner 3 = Karşıyaka Matematik Özel Ders.
--
-- Rules checked for every owner (RAISE EXCEPTION with a clear message, and nothing is changed, because the whole file
-- is one transaction):
--   * the account exists, its email is verified, its status is ACTIVE and it is not an ADMIN account;
--   * it is not already a member of a provider other than the demo provider it is meant for (the schema has
--     UNIQUE (account_id) on provider_member, and ProviderServiceImpl.create / ProviderInvitationServiceImpl.accept answer
--     409 ALREADY_PROVIDER_MEMBER; the existing non-demo provider is never touched);
--   * the three emails are different accounts (the same account cannot own two providers).
--
-- Account type: the API never changes account_type itself. Only a PROVIDER_MANAGER account may create a provider or accept an
-- invitation (@PreAuthorize hasRole('PROVIDER_MANAGER') in ProviderController / ProviderInvitationController); the type is
-- chosen at sign-up. So a USER account is switched to PROVIDER_MANAGER here, and token_version is raised (like
-- AccountRepository.bumpTokenVersion) so old tokens stop working and the next login/refresh carries the new type.
--
-- The owner is added first, then the no-login demo manager of that provider is removed from provider_member, so the
-- provider never has zero ACTIVE managers (it would be hidden from the public). The demo manager ACCOUNTS stay until
-- cleanup.sql removes them. Running this file twice is safe.

BEGIN;
SET LOCAL search_path TO kursbul, public;

DO $demo_link$
DECLARE
    v_emails   text[] := array[:OWNER1_EMAIL, :OWNER2_EMAIL, :OWNER3_EMAIL];
    v_email    text;
    n          int;
    v_prov     uuid;
    v_acc      account%rowtype;
    v_other    uuid;
BEGIN
    FOR n IN 1..3 LOOP
        v_email := v_emails[n];
        v_prov := md5('kursbul-demo:provider:' || n)::uuid;

        IF not exists (select 1 from provider where id = v_prov) THEN
            RAISE EXCEPTION 'Demo provider % does not exist. Run seed.sql first.', n;
        END IF;

        select * into v_acc from account where email = v_email::citext;   -- citext: case-insensitive
        IF not found THEN
            RAISE EXCEPTION 'Owner %: no account with the email "%". Register it on kursbul.app first.', n, v_email;
        END IF;
        IF v_acc.email_verified_at is null THEN
            RAISE EXCEPTION 'Owner % (%): the email is not verified yet. Verify it in the app first.', n, v_email;
        END IF;
        IF v_acc.status <> 'ACTIVE' THEN
            RAISE EXCEPTION 'Owner % (%): the account is not ACTIVE.', n, v_email;
        END IF;
        IF v_acc.account_type = 'ADMIN' THEN
            RAISE EXCEPTION 'Owner % (%): this is an ADMIN account; an admin cannot be made a provider manager.', n, v_email;
        END IF;
        IF v_acc.email like '%@demo.kursbul.app' THEN
            RAISE EXCEPTION 'Owner % (%): this is a demo manager account, not a real owner.', n, v_email;
        END IF;

        select provider_id into v_other from provider_member
         where account_id = v_acc.id and provider_id <> v_prov limit 1;
        IF found THEN
            RAISE EXCEPTION 'Owner % (%): this account already manages another provider (%). An account can manage only one provider; use a different account.',
                n, v_email, v_other;
        END IF;

        IF v_acc.account_type <> 'PROVIDER_MANAGER' THEN
            update account set account_type = 'PROVIDER_MANAGER', token_version = token_version + 1, updated_at = now()
             where id = v_acc.id;
        END IF;

        insert into provider_member (provider_id, account_id, role) values (v_prov, v_acc.id, 'OWNER')
        on conflict (provider_id, account_id) do update set role = 'OWNER';

        -- Remove the no-login demo manager of this provider (the owner above keeps the provider public).
        delete from provider_member
         where provider_id = v_prov
           and account_id in (select id from account where email like 'demo-manager-_@demo.kursbul.app');
    END LOOP;
END
$demo_link$;

COMMIT;
