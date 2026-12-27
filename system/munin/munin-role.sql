-- Read-only role for the vulubu Munin plugins (system/munin/vulubu_).
-- Run as a superuser, connected to the vulubu database:
--   sudo -u postgres psql -d <database> -f munin-role.sql
-- Grants are by column where a table holds personal data: the role never
-- reads an e-mail address, a password, a pseudo, a title or a review.

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'vulubu_munin') THEN
        CREATE ROLE vulubu_munin LOGIN;
    END IF;
    EXECUTE format('GRANT CONNECT ON DATABASE %I TO vulubu_munin', current_database());
END
$$;

ALTER ROLE vulubu_munin SET default_transaction_read_only = on;

GRANT USAGE ON SCHEMA public TO vulubu_munin;

GRANT SELECT (id, is_active, date_joined)            ON accounts_user           TO vulubu_munin;
GRANT SELECT (user_id, last_seen_at)                 ON accounts_profile        TO vulubu_munin;
GRANT SELECT (id, provider)                          ON accounts_social_account TO vulubu_munin;
GRANT SELECT (id)                                    ON social_follow           TO vulubu_munin;
GRANT SELECT (id)                                    ON social_block            TO vulubu_munin;
GRANT SELECT (id, status)                            ON social_report           TO vulubu_munin;
GRANT SELECT (id, work_type, status, created_at, deleted_at) ON entries_entry   TO vulubu_munin;
GRANT SELECT (id, type)                              ON catalog_work            TO vulubu_munin;
GRANT SELECT (work_id, status, provider)             ON catalog_artwork         TO vulubu_munin;
GRANT SELECT (id, provider, fetched_at)              ON catalog_lookup_cache    TO vulubu_munin;
GRANT SELECT (day, android_sdk)                      ON stats_login_version     TO vulubu_munin;
