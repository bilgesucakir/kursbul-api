-- V28: two-factor sign-in for admins (docs 13 and 23, owner decision A4).
-- Runs in schema "kursbul" (Flyway default schema).
--
-- admin_two_factor: one row per admin that started enrolment. The TOTP secret is stored only encrypted (FieldEncryptor,
-- AES-256-GCM, "v1:..."), never in clear and never logged. The row exists from "enrolment started" (confirmed_at null: 2FA is NOT
-- on yet and the secret may be replaced by starting again); 2FA is on once confirmed_at is set (the first code was proved).
-- last_used_step is the 30-second step (unix seconds / 30) of the newest accepted code: a step at or below it is refused, so one
-- code works once.
-- admin_recovery_code: the one-time recovery codes made when 2FA is confirmed. Only HMAC-SHA256(TOKEN_PEPPER) of the code is stored.
--
-- Turning 2FA off for an admin (lost device and lost recovery codes) is SQL by the database owner, never an API route:
--   delete from admin_recovery_code where account_id = '<admin account id>';
--   delete from admin_two_factor where account_id = '<admin account id>';
-- Both tables go with the account (ON DELETE CASCADE).

create table admin_two_factor (
    account_id     uuid          not null,
    secret_enc     varchar(512)  not null,
    confirmed_at   timestamptz,
    last_used_step bigint        not null default 0,
    created_at     timestamptz   not null default now(),
    constraint pk_admin_two_factor primary key (account_id),
    constraint fk_admin_two_factor_account foreign key (account_id) references account (id) on delete cascade,
    constraint ck_admin_two_factor_step check (last_used_step >= 0)
);

create table admin_recovery_code (
    id         uuid         not null,
    account_id uuid         not null,
    code_hash  varchar(128) not null,
    used_at    timestamptz,
    created_at timestamptz  not null default now(),
    constraint pk_admin_recovery_code primary key (id),
    constraint uq_admin_recovery_code unique (account_id, code_hash),
    constraint fk_admin_recovery_code_account foreign key (account_id) references account (id) on delete cascade
);
