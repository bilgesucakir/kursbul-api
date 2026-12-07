-- V27: sponsor promotions, "Kampanyalar" (docs 28, 12, 23).
-- Runs in schema "kursbul" (Flyway default schema).
-- A deal Kursbul makes with a sponsor for its users (a brand's code for a week). Made only by the Kursbul admin, not tied to a
-- provider or a course (no foreign key to either), shown to signed-in users while status = ACTIVE and now is between starts_at
-- and ends_at. No personal data and no record of who copied a code. logo_image_id is ready for the sponsor logo; the image flow
-- (doc 25) is bound to a provider today, so no route sets it yet.

create table promotion (
    id            uuid          not null,
    sponsor_name  varchar(100)  not null,
    title_tr      varchar(100)  not null,
    title_en      varchar(100)  not null,
    body_tr       varchar(1000),
    body_en       varchar(1000),
    code          varchar(40),
    url           varchar(300),
    logo_image_id uuid,
    starts_at     timestamptz   not null,
    ends_at       timestamptz   not null,
    status        varchar(20)   not null default 'DRAFT',
    sort_order    integer       not null default 0,
    created_by    uuid,
    created_at    timestamptz   not null default now(),
    updated_at    timestamptz   not null default now(),
    version       integer       not null default 0,
    constraint pk_promotion primary key (id),
    constraint fk_promotion_logo_image foreign key (logo_image_id) references image (id) on delete set null,
    constraint fk_promotion_created_by foreign key (created_by) references account (id) on delete set null,
    constraint ck_promotion_status check (status in ('DRAFT', 'ACTIVE', 'ENDED')),
    constraint ck_promotion_period check (ends_at > starts_at),
    constraint ck_promotion_url check (url is null or url like 'https://%'),
    constraint ck_promotion_sort_order check (sort_order between 0 and 9999)
);
-- The page of the users: active promotions in their order. The admin list filters by status.
create index ix_promotion_status_order on promotion (status, sort_order, starts_at, id);
-- The foreign keys (on delete set null needs them findable).
create index ix_promotion_created_by on promotion (created_by) where created_by is not null;
create index ix_promotion_logo_image on promotion (logo_image_id) where logo_image_id is not null;
