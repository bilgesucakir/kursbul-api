-- V35: application steps as quiet lines inside the chat thread (doc 21, section "Application steps in the thread").
-- Runs in schema "kursbul" (Flyway default schema).
-- A message is either a TEXT message (needs a body) or an APPLICATION_EVENT (a step line: no body, no sender account; a snapshot of the
-- status, the course name and, for a tryout invitation, the time and place; never the tryout notes or anything from the form).

alter table message alter column body drop not null;

alter table message add column kind              varchar(30)  not null default 'TEXT';
alter table message add column application_id    uuid;
alter table message add column event_status      varchar(30);
alter table message add column event_course_name varchar(150);
alter table message add column tryout_at         timestamptz;
alter table message add column tryout_place      varchar(200);

alter table message add constraint fk_message_application foreign key (application_id) references application (id) on delete set null;
alter table message add constraint ck_message_kind check (kind in ('TEXT', 'APPLICATION_EVENT'));
alter table message add constraint ck_message_event_status check (event_status is null or event_status in
    ('SUBMITTED', 'IN_REVIEW', 'TRYOUT_PENDING', 'ACCEPTED', 'REJECTED', 'WITHDRAWN', 'LEFT', 'REMOVED', 'COURSE_DELETED'));
alter table message add constraint ck_message_kind_fields check (
    (kind = 'TEXT' and body is not null and event_status is null and application_id is null)
    or (kind = 'APPLICATION_EVENT' and event_status is not null and sender_account_id is null));

create index ix_message_application on message (application_id) where application_id is not null;
