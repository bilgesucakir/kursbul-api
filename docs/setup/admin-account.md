# Creating a platform admin account

There is **no API route** that creates an admin or changes an account's role (sign-up only accepts `USER` and `PROVIDER_MANAGER`, doc 13). An admin is made by hand, once per person, by whoever owns the database.

1. The person signs up with a normal account (web or app) and verifies the email. Use a work address of their own; the admin tools need a **verified** email.
2. The database owner promotes the account. In the Neon SQL editor, or `psql` with the owner role (never the app's own user, and never from the application):

```sql
-- Replace the placeholder with the person's real address. Check that exactly one row is changed.
update kursbul.account
   set account_type = 'ADMIN'
 where email = 'admin-person@example.com';
```

3. The person logs in again (the app reads the role from the database on every request, nothing else to refresh). Their sign-ins are recorded in the activity log as `ADMIN_LOGIN` ([doc 23](../23-api-admin.md)).

To take the role away, set `account_type` back to `USER` (or `PROVIDER_MANAGER`). Do not leave an admin account without a strong, unique password; an admin who also manages a provider should use a separate account for that. The API never suspends an admin account (409 `ADMIN_ACCOUNT_PROTECTED`), so removing the role is the only way. For local development the tests do the same with SQL; `local` profile users can run the statement against their own local database.

Nothing in this file is a secret: no addresses, passwords or tokens are stored in the repository.

## Two-factor sign-in (from 2026-12-07)

Every admin route needs two-factor sign-in switched on for the admin (403 `ADMIN_2FA_REQUIRED` otherwise, [doc 23 section 9](../23-api-admin.md)). **Enrol straight after step 2**, before anyone else could use that session: in the web (or with the API) call `POST /api/v1/accounts/{accountId}/two-factor/enrolment`, scan the QR code or type the secret into an authenticator app, confirm with the first code (`POST .../two-factor/confirm`) and **store the ten recovery codes safely** (they are shown once). From then on every sign-in (password, Google, Apple) asks for a code.

Lost phone and lost recovery codes: the database owner resets it with SQL (there is no API route), and the admin enrols again:

```sql
delete from kursbul.admin_recovery_code where account_id = '<the admin account id>';
delete from kursbul.admin_two_factor    where account_id = '<the admin account id>';
```
