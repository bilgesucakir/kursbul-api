-- Kursbul demo data: CLEANUP. Deletes ALL demo data, in one transaction. Run by hand on the TEST database only.
--
-- Removes the three demo providers (fixed ids derived from md5('kursbul-demo:provider:N')) with their locations,
-- courses, schedules, images, and anything users created against them (saved courses, applications, conversations,
-- reviews, reports, notifications, activity log rows), the owner links made by link-owners.sql, and the no-login demo
-- manager accounts (demo-manager-N@demo.kursbul.app).
--
-- REAL OWNER ACCOUNTS ARE NEVER DELETED OR CHANGED. The account type of an owner that link-owners.sql switched stays
-- PROVIDER_MANAGER (it is not reverted); the owner can delete the account in the app. Non-demo rows are not touched
-- (for example the provider "Kadıköy Gençlik Spor Kulübü" and its owner).

BEGIN;
SET LOCAL search_path TO kursbul, public;

-- ---------------------------------------------------------------------------------------------------------------------
-- Delete every demo row (shared by seed.sql and cleanup.sql: keep both copies identical).
-- Demo = the three providers with the fixed ids below (and everything that hangs off them), plus the no-login
-- demo manager accounts (email demo-manager-N at demo.kursbul.app). Real owner accounts and every other row are never touched.
-- ---------------------------------------------------------------------------------------------------------------------
DO $demo_cleanup$
DECLARE
    v_prov   uuid[] := array[md5('kursbul-demo:provider:1')::uuid, md5('kursbul-demo:provider:2')::uuid, md5('kursbul-demo:provider:3')::uuid];
    v_course uuid[];
    v_loc    uuid[];
    v_app    uuid[];
    v_conv   uuid[];
    v_img    uuid[];
    v_rev    uuid[];
    v_msg    uuid[];
    v_acc    uuid[];
    v_text   text[];
BEGIN
    select coalesce(array_agg(id), '{}') into v_course from course where provider_id = any (v_prov);
    select coalesce(array_agg(id), '{}') into v_loc from location where provider_id = any (v_prov);
    select coalesce(array_agg(id), '{}') into v_conv from conversation where provider_id = any (v_prov);
    select coalesce(array_agg(id), '{}') into v_img from image where provider_id = any (v_prov);
    select coalesce(array_agg(id), '{}') into v_rev from review where course_id = any (v_course);
    select coalesce(array_agg(id), '{}') into v_msg from message where conversation_id = any (v_conv);
    -- Applications of the demo courses, and orphans left by an earlier course delete (course_id set null, status COURSE_DELETED).
    select coalesce(array_agg(id), '{}') into v_app from application
     where course_id = any (v_course) or starts_with(provider_name_snapshot, 'Demo · ');
    select coalesce(array_agg(id), '{}') into v_acc from account where email like 'demo-manager-_@demo.kursbul.app';

    select coalesce(array_agg(x::text), '{}') into v_text
      from unnest(v_prov || v_course || v_loc || v_app || v_conv) as x;

    -- Reports about demo things (plain uuid target, no foreign key).
    delete from report where target_id = any (v_prov || v_course || v_img || v_rev || v_msg);
    -- Notifications whose payload mentions a demo id (the payload is free jsonb, so match its text).
    delete from notification n
     where n.payload is not null and exists (select 1 from unnest(v_text) t where n.payload::text like '%' || t || '%');
    -- Activity log has no foreign keys on purpose.
    delete from activity_log
     where provider_id = any (v_prov)
        or target_id = any (v_prov || v_course || v_loc || v_app || v_conv || v_img)
        or actor_account_id = any (v_acc) or subject_account_id = any (v_acc);
    -- Applications (application_health and consent_record rows of an application cascade).
    delete from application where id = any (v_app);
    -- Courses: schedule slots, other fees, sub-branches, disability types, announcements, events, reads, reviews,
    -- daily counters, saved_course and course photos cascade.
    delete from course where id = any (v_course);
    -- Providers: members (the link of any real owner too), key people, service areas, locations (+ accessibility, transit
    -- stops, venue photos), images (the trigger queues their R2 files), invitations, conversations (+ messages),
    -- export jobs, memberships and monthly_summary_sent cascade.
    delete from provider where id = any (v_prov);
    -- The no-login demo manager accounts (their consent rows, tokens and notifications cascade).
    delete from account where id = any (v_acc);
END
$demo_cleanup$;

COMMIT;
