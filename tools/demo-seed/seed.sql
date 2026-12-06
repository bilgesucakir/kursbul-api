-- Kursbul demo data: SEED. Three demo providers with a location and published courses each.
-- TEST database only, run by hand (see README.md). NOT a Flyway migration: it never runs automatically.
-- One transaction. Idempotent: it first deletes every demo row (same logic as cleanup.sql), then inserts again, so a
-- second run gives the same result. NOTE: a rerun also removes the owner links made by link-owners.sql; run that again.
-- Markers: fixed ids from md5('kursbul-demo:...'), provider names start with "Demo · ", emails end with @demo.kursbul.app.
-- (provider and course have no slug column, so there are no demo- slugs.)
-- The file is UTF-8 (Turkish text); the runner must read it as UTF-8.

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

-- ---------------------------------------------------------------------------------------------------------------------
-- 1. No-login demo manager accounts. A provider is public only while it has a member whose account is ACTIVE
--    (util/search/PublicVisibility), so every provider needs one manager at insert time. No auth_identity row is created:
--    login() then verifies the password against a dummy hash and always answers INVALID_CREDENTIALS. Email verified,
--    type PROVIDER_MANAGER. link-owners.sql replaces these members by the real owners.
-- ---------------------------------------------------------------------------------------------------------------------
insert into account (id, account_type, email, email_verified_at, first_name, last_name, birth_date, status, token_version)
values (md5('kursbul-demo:account:1')::uuid, 'PROVIDER_MANAGER', 'demo-manager-1@demo.kursbul.app', now(), 'Demo', 'Yönetici 1', date '1985-01-01', 'ACTIVE', 0),
       (md5('kursbul-demo:account:2')::uuid, 'PROVIDER_MANAGER', 'demo-manager-2@demo.kursbul.app', now(), 'Demo', 'Yönetici 2', date '1985-01-01', 'ACTIVE', 0),
       (md5('kursbul-demo:account:3')::uuid, 'PROVIDER_MANAGER', 'demo-manager-3@demo.kursbul.app', now(), 'Demo', 'Yönetici 3', date '1985-01-01', 'ACTIVE', 0);

-- The consent rows sign-up writes (TERMS and PRIVACY_NOTICE, the current legal versions of application.yml).
insert into consent_record (id, account_id, consent_type, text_version, given_at)
select md5('kursbul-demo:consent:' || a.n || ':' || t.ct)::uuid, md5('kursbul-demo:account:' || a.n)::uuid, t.ct, '2026-12-01', now()
  from generate_series(1, 3) as a (n)
 cross join (values ('TERMS'), ('PRIVACY_NOTICE')) as t (ct);

-- ---------------------------------------------------------------------------------------------------------------------
-- 2. Providers (plan DEFAULT, like ProviderServiceImpl.create). There is no slug column on provider / course: the demo
--    marker is the fixed id, the name prefix "Demo · " and the contact email at demo.kursbul.app.
--    Phones are obviously fake (0850 000 00 0X, stored as +90850000000X).
-- ---------------------------------------------------------------------------------------------------------------------
insert into provider (id, provider_type, name, description, phone, email, working_hours_text, activities_text,
                      works_with_disabilities, plan_id)
values
  (md5('kursbul-demo:provider:1')::uuid, 'CLUB', 'Demo · Kadıköy Voleybol Kulübü',
   'Kadıköy''de çocuklara ve yetişkinlere yönelik voleybol ve yüzme eğitimi veren, deneyimli antrenörlerden oluşan bir spor kulübüdür. Bu sayfa, Kursbul uygulamasını tanıtmak için hazırlanmış bir demo kaydıdır.',
   '+908500000001', 'iletisim-1@demo.kursbul.app', 'Hafta içi 16:00 - 21:30, cumartesi 10:00 - 15:00',
   'Kız voleybol okulu, yetişkin yüzme kursu', false, (select id from plan where code = 'DEFAULT')),
  (md5('kursbul-demo:provider:2')::uuid, 'SCHOOL', 'Demo · Çankaya Sanat ve Müzik Atölyesi',
   'Çankaya''da çocuklara piyano ve resim dersleri veren küçük bir sanat ve müzik atölyesidir. Her yaştan çocuğu, kendi hızında ilerleyebileceği sakin bir ortamda ağırlıyoruz. Bu sayfa, Kursbul uygulamasını tanıtmak için hazırlanmış bir demo kaydıdır.',
   '+908500000002', 'iletisim-2@demo.kursbul.app', 'Hafta içi 15:00 - 19:30, cumartesi 10:00 - 14:00',
   'Piyano, resim', false, (select id from plan where code = 'DEFAULT')),
  (md5('kursbul-demo:provider:3')::uuid, 'INDIVIDUAL', 'Demo · Karşıyaka Matematik Özel Ders',
   'Karşıyaka''da ortaokul öğrencilerine birebir matematik dersi veren bireysel bir eğitmenim. Dersleri öğrencinin eksiklerine göre planlıyor, düzenli geri bildirim paylaşıyorum. Bu sayfa, Kursbul uygulamasını tanıtmak için hazırlanmış bir demo kaydıdır.',
   '+908500000003', 'iletisim-3@demo.kursbul.app', 'Hafta içi 16:00 - 20:00, cumartesi 10:00 - 13:00',
   'Ortaokul matematik özel ders', false, (select id from plan where code = 'DEFAULT'));

-- Managers: one OWNER each (provider_member: one provider per account).
insert into provider_member (provider_id, account_id, role)
select md5('kursbul-demo:provider:' || n)::uuid, md5('kursbul-demo:account:' || n)::uuid, 'OWNER'
  from generate_series(1, 3) as g (n);

-- ---------------------------------------------------------------------------------------------------------------------
-- 3. Locations: one primary venue each (needed to publish: ProviderServiceImpl.completeness). City / district /
--    neighbourhood are looked up by slug. A real pin (has_coordinates = true) inside the district; the first two show their
--    exact address, the tutor shows only il / ilçe / mahalle.
-- ---------------------------------------------------------------------------------------------------------------------
insert into location (id, provider_id, label, address_line, show_exact_address, district_id, neighborhood_id, geo,
                      has_coordinates, is_primary, other_accessibility_text)
select md5('kursbul-demo:location:' || v.n)::uuid, md5('kursbul-demo:provider:' || v.n)::uuid, v.label, v.address, v.show_exact,
       d.id, nb.id, public.st_setsrid(public.st_makepoint(v.lon, v.lat), 4326)::public.geography, true, true, v.note
  from (values
        (1, 'istanbul', 'kadikoy', 'caferaga', 'Moda Spor Salonu', 'Bahariye Caddesi, Moda Spor Salonu', true, 29.0254, 40.9889, 'Salon girişinde rampa bulunmaktadır.'),
        (2, 'ankara', 'cankaya', 'kocatepe', 'Atölye', 'Olgunlar Sokağı No: 5, Kat: 2', true, 32.8570, 39.9100, null),
        (3, 'izmir', 'karsiyaka', 'alaybey', 'Çalışma odası', null, false, 27.1100, 38.4605, null)
       ) as v (n, city_slug, district_slug, nb_slug, label, address, show_exact, lon, lat, note)
  join city c on c.slug = v.city_slug
  join district d on d.city_id = c.id and d.slug = v.district_slug
  join neighborhood nb on nb.district_id = d.id and nb.slug = v.nb_slug;

-- Accessibility answers: the API requires all five features.
insert into location_accessibility (location_id, feature, available)
select md5('kursbul-demo:location:' || v.n)::uuid, f.feature, case when f.feature in ('ACCESSIBLE_PARKING') then false else v.good end
  from (values (1, true), (2, true), (3, false)) as v (n, good)
 cross join (values ('STEP_FREE_ACCESS'), ('LIFT_OR_SINGLE_FLOOR'), ('ACCESSIBLE_TOILET'), ('ACCESSIBLE_CHANGING_ROOM'),
                    ('ACCESSIBLE_PARKING')) as f (feature);

-- ---------------------------------------------------------------------------------------------------------------------
-- 4. Courses: status PUBLISHED, published_at set, accepting_applications true, no admin hold (what CourseServiceImpl.publish
--    leaves behind). Every CHECK of V1/V7/V10 is respected: SPORTS-only fields only on sports courses, EDUCATION has grades
--    and no age, paid courses have amount and billing period, equipment flags and descriptions consistent.
-- ---------------------------------------------------------------------------------------------------------------------
insert into course (id, provider_id, status, type, lesson_format, name, description, branch_id, is_para, location_mode, location_id,
                    gender, age_min, age_max, grade_min, grade_max, all_grade_levels, level, tryout_required, free_trial,
                    disability_approach, health_warnings, health_report_required, period_type, start_date, end_date,
                    is_free, price_amount, currency, billing_period, price_notes, equipment_needed, equipment_provided,
                    equipment_buy, equipment_rent, equipment_description, equipment_cost_note, has_other_fees, capacity,
                    accepting_applications, instructor_count, published_at)
select md5('kursbul-demo:course:' || v.n)::uuid, md5('kursbul-demo:provider:' || v.pn)::uuid, 'PUBLISHED', v.type, v.fmt, v.name, v.descr,
       b.id, false, 'VENUE', md5('kursbul-demo:location:' || v.pn)::uuid,
       v.gender, v.age_min, v.age_max, v.grade_min, v.grade_max, false, v.level, v.tryout, v.trial,
       'STANDARD', v.health, v.health_report, v.period, v.sdate, v.edate,
       false, v.price, 'TRY', v.billing, v.price_note, v.eq_needed, v.eq_needed and v.eq_provided,
       v.eq_needed and v.eq_buy, false, v.eq_descr, null, v.other_fees, v.capacity,
       true, v.instructors, now()
  from (values
    (1, 1, 'SPORTS', 'GROUP', 'voleybol', 'Kız Voleybol Okulu (10-14 yaş)',
     'Voleybolla yeni tanışan ya da temelini güçlendirmek isteyen 10-14 yaş arası kız çocukları için hazırlanmış grup çalışmasıdır. Pas, manşet, servis ve temel takım oyunu birlikte çalışılır. Kayıttan önce kısa bir deneme seansı yapılır; seans bir eleme değil, grubu seviyenize göre oluşturmamıza yardımcı olur. Antrenmanlar kapalı spor salonunda yapılır.',
     'FEMALE', 10, 14, null::int, null::int, 'BEGINNER', true, false,
     'Kursa başlamadan önce varsa sağlık durumunuzu antrenöre bildirmenizi rica ederiz.', true,
     'ALL_YEAR', null::date, null::date, 1800.00, 'MONTHLY', 'Fiyata salon kullanımı ve antrenör ücreti dahildir.',
     true, true, false, 'Antrenmanlarda kullanılan top ve filelar kulüp tarafından sağlanır.', false, 20, 2::int),
    (2, 1, 'SPORTS', 'GROUP', 'yuzme', 'Yetişkin Yüzme Kursu',
     'Hiç yüzme bilmeyen ya da tekniğini geliştirmek isteyen yetişkinler için küçük gruplarla yürütülen bir kurstur. Suya alışma ile başlanır, serbest stil ve sırtüstü yüzme adım adım öğretilir. Her dersin başında kısa bir ısınma yapılır.',
     'ALL', 18, null::int, null::int, null::int, 'BEGINNER', false, true,
     'Kalp, solunum ya da cilt rahatsızlığınız varsa kayıttan önce doktorunuza danışmanızı öneririz.', true,
     'SEASONAL', date '2027-02-01', date '2027-06-30', 3600.00, 'PER_TERM', 'Fiyat dönemin tamamı içindir.',
     true, false, true, 'Mayo, bone ve yüzücü gözlüğü katılımcı tarafından temin edilir.', false, 10, 1::int),
    (3, 2, 'MUSIC', 'GROUP', 'piyano', 'Çocuklar İçin Piyano (Grup, Başlangıç)',
     'Müzikle ilk kez tanışan çocuklara yönelik, küçük gruplarla yürütülen başlangıç düzeyi piyano dersidir. Nota okuma, ritim ve basit parçalar oyunlarla öğretilir. Derslerde atölyedeki piyanolar kullanılır; evde çalışmak için bir klavye edinmenizi öneririz.',
     'ALL', 7, 14, null::int, null::int, 'BEGINNER', false, true,
     null, false,
     'ALL_YEAR', null::date, null::date, 2200.00, 'MONTHLY', null,
     false, false, false, null, false, 6, 1::int),
    (4, 2, 'ART', 'GROUP', 'resim', 'Çocuklar İçin Resim Atölyesi',
     'Çocukların hayal gücünü serbestçe kullanabileceği, suluboya ve karakalemle çalışılan haftalık resim atölyesidir. Her dönem küçük bir sergiyle sonlanır. Boyalar ve kağıtlar atölye tarafından hazırlanır.',
     'ALL', 6, 12, null::int, null::int, null, false, true,
     null, false,
     'ALL_YEAR', null::date, null::date, 1500.00, 'MONTHLY', null,
     true, true, false, 'Boyalar, fırçalar ve kağıtlar atölye tarafından sağlanır.', true, 12, 1::int),
    (5, 3, 'EDUCATION', 'ONE_TO_ONE', 'matematik', 'Ortaokul Matematik Özel Ders (5.-8. sınıf)',
     'Ortaokul öğrencileri için birebir yürütülen matematik dersidir. İlk derste öğrencinin düzeyi belirlenir, ardından okuldaki konularla uyumlu bir çalışma planı hazırlanır. Her ders sonunda veliye kısa bir bilgi verilir.',
     'ALL', null::int, null::int, 5, 8, null, false, true,
     null, false,
     'ALL_YEAR', null::date, null::date, 600.00, 'PER_SESSION', 'Ücret ders başınadır; ilk deneme dersi ücretsizdir.',
     false, false, false, null, false, null::int, 1::int)
  ) as v (n, pn, type, fmt, branch_slug, name, descr, gender, age_min, age_max, grade_min, grade_max, level, tryout, trial,
          health, health_report, period, sdate, edate, price, billing, price_note, eq_needed, eq_provided, eq_buy,
          eq_descr, other_fees, capacity, instructors)
  join branch b on b.slug = v.branch_slug;

-- Sub-branches (must belong to the course branch).
insert into course_sub_branch (course_id, sub_branch_id)
select md5('kursbul-demo:course:' || v.n)::uuid, sb.id
  from (values (1, 'voleybol', 'salon-voleybolu'), (2, 'yuzme', 'serbest'), (4, 'resim', 'suluboya'), (4, 'resim', 'karakalem')) as v (n, b_slug, s_slug)
  join branch b on b.slug = v.b_slug
  join sub_branch sb on sb.branch_id = b.id and sb.slug = v.s_slug;

-- Weekly schedule (day 1 = Monday ... 7 = Sunday).
insert into course_schedule_slot (id, course_id, day_of_week, start_time, end_time)
select md5('kursbul-demo:slot:' || v.n || ':' || v.d)::uuid, md5('kursbul-demo:course:' || v.n)::uuid, v.d, v.st, v.en
  from (values
        (1, 2, time '17:30', time '19:00'), (1, 4, time '17:30', time '19:00'),
        (2, 1, time '20:00', time '21:00'), (2, 3, time '20:00', time '21:00'),
        (3, 6, time '10:00', time '11:00'),
        (4, 3, time '16:30', time '18:00'), (4, 6, time '11:30', time '13:00'),
        (5, 1, time '17:00', time '18:00'), (5, 3, time '17:00', time '18:00'), (5, 6, time '11:00', time '12:00')
       ) as v (n, d, st, en);

-- Course 4 lists one other fee (names only).
insert into course_other_fee (id, course_id, name, sort_order)
values (md5('kursbul-demo:fee:4:1')::uuid, md5('kursbul-demo:course:4')::uuid, 'Dönem sonu sergi çerçeve bedeli', 0);

COMMIT;
