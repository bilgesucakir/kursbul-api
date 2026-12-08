-- V34: equipment, Malzeme takibi with Excel / CSV upload (club management steps M5 and M2, docs 29 and 34).
-- Runs in schema "kursbul" (Flyway default schema).

-- 1. One equipment type of a kurum. name is what the kurum typed (trimmed); name_key is the match key: the trimmed name lower-cased with the
-- Turkish rules (I -> dotless i, dotted capital I -> i), made by the service. Inner spaces and accents are never touched. The total is the quantity
-- the kurum owns (given-away and lost pieces are already taken off); "available" is computed (total minus what is out on returnable loans).
create table equipment_item (
    id              uuid          not null,
    provider_id     uuid          not null,
    name            varchar(100)  not null,
    name_key        varchar(120)  not null,
    total_quantity  integer       not null default 0,
    note            varchar(500),
    created_by      uuid,
    created_at      timestamptz   not null default now(),
    updated_at      timestamptz   not null default now(),
    version         integer       not null default 0,
    constraint pk_equipment_item primary key (id),
    constraint fk_equipment_item_provider foreign key (provider_id) references provider (id) on delete cascade,
    constraint fk_equipment_item_created_by foreign key (created_by) references account (id) on delete set null,
    constraint ck_equipment_item_total check (total_quantity >= 0 and total_quantity <= 10000000),
    constraint ck_equipment_item_name check (length(btrim(name)) > 0)
);
create unique index uq_equipment_item_name_key on equipment_item (provider_id, name_key);
create index ix_equipment_item_created_by on equipment_item (created_by) where created_by is not null;

-- 2. One give-out of an item to one student. returnable = "Geri alınacak" (a loan: it counts as out until it is taken back) or false =
-- "Geri alınmayacak" (given for good: the total went down when it was given, the row only keeps the history). A returnable loan is open while
-- returned_quantity < quantity; returns may be partial. lost_quantity and damaged_quantity count the pieces of the returns that came back as KAYIP
-- and HASARLI; returned_on and return_condition describe the latest return.
create table equipment_loan (
    id                uuid         not null,
    item_id           uuid         not null,
    student_id        uuid         not null,
    quantity          integer      not null,
    returnable        boolean      not null,
    given_on          date         not null,
    expected_back_on  date,
    returned_quantity integer      not null default 0,
    lost_quantity     integer      not null default 0,
    damaged_quantity  integer      not null default 0,
    returned_on       date,
    return_condition  varchar(20),
    note              varchar(500),
    recorded_by       uuid,
    returned_by       uuid,
    created_at        timestamptz  not null default now(),
    updated_at        timestamptz  not null default now(),
    version           integer      not null default 0,
    constraint pk_equipment_loan primary key (id),
    constraint fk_equipment_loan_item foreign key (item_id) references equipment_item (id) on delete cascade,
    constraint fk_equipment_loan_student foreign key (student_id) references student (id) on delete cascade,
    constraint fk_equipment_loan_recorded_by foreign key (recorded_by) references account (id) on delete set null,
    constraint fk_equipment_loan_returned_by foreign key (returned_by) references account (id) on delete set null,
    constraint ck_equipment_loan_quantity check (quantity > 0 and quantity <= 1000000),
    constraint ck_equipment_loan_returned check (returned_quantity >= 0 and returned_quantity <= quantity
        and lost_quantity >= 0 and damaged_quantity >= 0 and lost_quantity + damaged_quantity <= returned_quantity),
    constraint ck_equipment_loan_not_returnable check (returnable or (returned_quantity = 0 and expected_back_on is null and returned_on is null)),
    constraint ck_equipment_loan_condition check (return_condition is null or return_condition in ('SAGLAM', 'HASARLI', 'KAYIP')),
    constraint ck_equipment_loan_returned_on check ((returned_on is null) = (return_condition is null))
);
-- "What is out" of an item (available count), the history of an item, a student's equipment, overdue returns.
create index ix_equipment_loan_item_open on equipment_loan (item_id) where returnable and returned_quantity < quantity;
create index ix_equipment_loan_item_given on equipment_loan (item_id, given_on desc);
create index ix_equipment_loan_student on equipment_loan (student_id, given_on desc);
create index ix_equipment_loan_overdue on equipment_loan (expected_back_on) where returnable and returned_quantity < quantity and expected_back_on is not null;
create index ix_equipment_loan_recorded_by on equipment_loan (recorded_by) where recorded_by is not null;
create index ix_equipment_loan_returned_by on equipment_loan (returned_by) where returned_by is not null;

-- 3. Every change of the total quantity, signed. The reason says why; loan_id links the automatic ones (GIVEN_AWAY, LOST_ON_RETURN) to their loan
-- (set null when the loan goes with its student: the number stays explained). total_after is the total after the change.
create table equipment_adjustment (
    id               uuid         not null,
    item_id          uuid         not null,
    delta            integer      not null,
    total_after      integer      not null,
    reason           varchar(30)  not null,
    adjusted_on      date         not null,
    note             varchar(500),
    loan_id          uuid,
    recorded_by      uuid,
    created_at       timestamptz  not null default now(),
    constraint pk_equipment_adjustment primary key (id),
    constraint fk_equipment_adjustment_item foreign key (item_id) references equipment_item (id) on delete cascade,
    constraint fk_equipment_adjustment_loan foreign key (loan_id) references equipment_loan (id) on delete set null,
    constraint fk_equipment_adjustment_recorded_by foreign key (recorded_by) references account (id) on delete set null,
    constraint ck_equipment_adjustment_delta check (delta <> 0),
    constraint ck_equipment_adjustment_total check (total_after >= 0),
    constraint ck_equipment_adjustment_reason check (reason in
        ('PURCHASED', 'EXCEL_IMPORT', 'LOST', 'DAMAGED', 'COUNT_CORRECTION', 'GIVEN_AWAY', 'LOST_ON_RETURN'))
);
create index ix_equipment_adjustment_item on equipment_adjustment (item_id, created_at desc);
create index ix_equipment_adjustment_loan on equipment_adjustment (loan_id) where loan_id is not null;
create index ix_equipment_adjustment_recorded_by on equipment_adjustment (recorded_by) where recorded_by is not null;

-- 4. The entitlement EQUIPMENT (doc 29 section 9, doc 27): on for PRO, FREE_PERIOD and DEFAULT, off for STARTER.
alter table plan_entitlement drop constraint ck_plan_entitlement_feature_key;
alter table plan_entitlement add constraint ck_plan_entitlement_feature_key check (feature_key in
    ('MAX_COURSES', 'MAX_MANAGERS', 'MAX_LOCATIONS', 'STATS_FUNNEL', 'STATS_DEMAND_INSIGHTS', 'EXPORT_EXCEL',
     'REPORT_PDF', 'COURSE_SPACE_EVENTS', 'CHAT', 'FEATURED_PLACEMENT', 'STUDENT_MANAGEMENT', 'ATTENDANCE', 'DUES', 'EQUIPMENT'));

insert into plan_entitlement (plan_id, feature_key, enabled, limit_value)
select p.id, 'EQUIPMENT', (p.code <> 'STARTER'), null
from plan p
where p.code in ('DEFAULT', 'PRO', 'FREE_PERIOD', 'STARTER')
on conflict (plan_id, feature_key) do nothing;
