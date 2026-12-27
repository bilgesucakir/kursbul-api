-- V41: the last day of a term (doc 33 section 1). Runs in schema "kursbul" (Flyway default schema).

-- Only for PER_TERM. Null = a record from before this column (or a client that does not send it): only the start is known.
alter table dues_payment add column period_end date;
alter table dues_payment add constraint ck_dues_payment_period_end check (
    period_end is null or (billing_period = 'PER_TERM' and period_end >= period_start));
