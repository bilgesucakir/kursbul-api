-- V24: more branches and the "Akıl ve Zeka Oyunları" category (owner decisions 2026-12-05).
-- Runs in schema "kursbul" (Flyway default schema).

-- 1. New category for mind and strategy games. CRAFTS_HOBBIES on purpose: SPORTS asks height / weight and tryouts,
--    EDUCATION asks the applicant's grade; neither fits chess or brain games.
insert into branch_category (slug, name_tr, name_en, type, sort_order) values
    ('akil-ve-zeka-oyunlari', 'Akıl ve Zeka Oyunları', 'Mind & Strategy Games', 'CRAFTS_HOBBIES', 20);

-- 2. New branches.
insert into branch (category_id, slug, name_tr, name_en, featured) values
    ((select id from branch_category where slug = 'raket-sporlari'), 'squash', 'Squash', 'Squash', false),
    ((select id from branch_category where slug = 'takim-sporlari'), 'ayak-tenisi', 'Ayak Tenisi', 'Foot Tennis (Futnet)', false),
    ((select id from branch_category where slug = 'akil-ve-zeka-oyunlari'), 'zeka-oyunlari', 'Zeka Oyunları', 'Brain Games', false);

insert into sub_branch (branch_id, slug, name_tr, name_en) values
    ((select id from branch where slug = 'zeka-oyunlari'), 'mangala', 'Mangala', 'Mangala'),
    ((select id from branch where slug = 'zeka-oyunlari'), 'go', 'Go', 'Go'),
    ((select id from branch where slug = 'zeka-oyunlari'), 'sudoku-ve-mantik-bulmacalari', 'Sudoku ve Mantık Bulmacaları', 'Sudoku & Logic Puzzles'),
    ((select id from branch where slug = 'zeka-oyunlari'), 'zeka-kupu', 'Zeka Küpü (Rubik)', 'Rubik''s Cube'),
    ((select id from branch where slug = 'zeka-oyunlari'), 'tangram-ve-geometrik-bulmacalar', 'Tangram ve Geometrik Bulmacalar', 'Tangram & Geometric Puzzles');

-- 3. Chess moves from Spor > Diğer to the new category. Existing chess courses follow their branch to CRAFTS_HOBBIES
--    and drop the sports-only fields (ck_course_sports_only allows them only for SPORTS).
update branch set category_id = (select id from branch_category where slug = 'akil-ve-zeka-oyunlari') where slug = 'satranc';
update course
   set type = 'CRAFTS_HOBBIES', tryout_required = false, is_para = false, health_report_required = false, gender = 'ALL'
 where branch_id = (select id from branch where slug = 'satranc') and type = 'SPORTS';

-- 4. "Klinik Pilates" becomes "Sağlık için Pilates" (pilates for back / neck problems, posture and the like). The slug
--    stays so existing courses keep their sub-branch; the old name and common searches become aliases.
update sub_branch set name_tr = 'Sağlık için Pilates', name_en = 'Pilates for Health'
 where slug = 'klinik-pilates' and branch_id = (select id from branch where slug = 'pilates');

-- 5. Search aliases (lower case, see ck_branch_alias_lower). Search folds Turkish letters, so one spelling is enough.
insert into branch_alias (branch_id, sub_branch_id, alias) values
    ((select id from branch where slug = 'pilates'), (select s.id from sub_branch s join branch b on b.id = s.branch_id where b.slug = 'pilates' and s.slug = 'klinik-pilates'), 'klinik pilates'),
    ((select id from branch where slug = 'pilates'), (select s.id from sub_branch s join branch b on b.id = s.branch_id where b.slug = 'pilates' and s.slug = 'klinik-pilates'), 'fıtık'),
    ((select id from branch where slug = 'pilates'), (select s.id from sub_branch s join branch b on b.id = s.branch_id where b.slug = 'pilates' and s.slug = 'klinik-pilates'), 'bel fıtığı'),
    ((select id from branch where slug = 'pilates'), (select s.id from sub_branch s join branch b on b.id = s.branch_id where b.slug = 'pilates' and s.slug = 'klinik-pilates'), 'boyun fıtığı'),
    ((select id from branch where slug = 'pilates'), (select s.id from sub_branch s join branch b on b.id = s.branch_id where b.slug = 'pilates' and s.slug = 'klinik-pilates'), 'skolyoz'),
    ((select id from branch where slug = 'pilates'), (select s.id from sub_branch s join branch b on b.id = s.branch_id where b.slug = 'pilates' and s.slug = 'klinik-pilates'), 'duruş bozukluğu'),
    ((select id from branch where slug = 'cimnastik'), (select s.id from sub_branch s join branch b on b.id = s.branch_id where b.slug = 'cimnastik' and s.slug = 'parkur'), 'parkour'),
    ((select id from branch where slug = 'cimnastik'), (select s.id from sub_branch s join branch b on b.id = s.branch_id where b.slug = 'cimnastik' and s.slug = 'parkur'), 'freerunning'),
    ((select id from branch where slug = 'cimnastik'), (select s.id from sub_branch s join branch b on b.id = s.branch_id where b.slug = 'cimnastik' and s.slug = 'parkur'), 'serbest koşu'),
    ((select id from branch where slug = 'ayak-tenisi'), null, 'futnet'),
    ((select id from branch where slug = 'zeka-oyunlari'), null, 'akıl oyunları'),
    ((select id from branch where slug = 'zeka-oyunlari'), null, 'strateji oyunları')
on conflict do nothing;
