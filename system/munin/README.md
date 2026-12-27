# Munin plugins for vulubu

`vulubu_` is a Munin wildcard plugin in Perl. It reads counts from PostgreSQL with a read-only role and draws them in the `vulubu` category. It does not use the project venv.

| Link | Graphs |
| --- | --- |
| `vulubu_accounts` | active accounts and Google-linked accounts; accounts created in the last 24 h, accounts seen in the last 7 days (`last_seen_at`) |
| `vulubu_social` | follows and blocks; reports waiting for moderation |
| `vulubu_entries` | entries per type, per status (deleted entries excluded); entries created in the last 24 h per type |
| `vulubu_catalog` | works per type; artwork per status (`pending` = waiting for download) |
| `vulubu_versions` | logins of the release app in the last 7 days, stacked by Android version (API ranges: <= 28, 29-31, 32-33, >= 34, unknown); anonymous rows, the day only (#37) |
| `vulubu_providers` | provider lookups in the last 5 minutes (answers written to the lookup cache); artwork in error per provider |

The graphs hold counts only: no pseudo, e-mail address or title.

Not covered: failed provider lookups and Google sign-in refusals are not stored in the database. They are only in the application log.

## Install

Debian packages: `munin-node`, `libdbi-perl`, `libdbd-pg-perl`.

1. Create the read-only role (column grants only):

   ```sh
   sudo -u postgres psql -d <database> -f system/munin/munin-role.sql
   ```

   Then let the `munin` system user log in as `vulubu_munin`, either with peer authentication and a `pg_ident.conf` map (`munin` → `vulubu_munin`), or with a password (`ALTER ROLE vulubu_munin PASSWORD '…'`) stored in a pgpass file that only `munin` can read, outside the repository.

2. Link the plugin once per group:

   ```sh
   for group in accounts social entries catalog providers versions; do
       sudo ln -s "$PWD/system/munin/vulubu_" "/etc/munin/plugins/vulubu_$group"
   done
   ```

   `munin-node-configure --suggest` also lists the groups.

3. Settings in `/etc/munin/plugin-conf.d/vulubu`:

   ```ini
   [vulubu_*]
   user munin
   env.dbname vulubu
   env.dbuser vulubu_munin
   # env.dbhost localhost
   # env.dbport 5432
   # env.PGPASSFILE /etc/munin/vulubu.pgpass
   ```

4. Test, then restart the node:

   ```sh
   sudo munin-run vulubu_accounts autoconf
   sudo munin-run vulubu_accounts config
   sudo munin-run vulubu_accounts
   sudo systemctl restart munin-node
   ```

## Checks

The `Munin` workflow runs `perl -c` and `perlcritic` on `system/munin/vulubu_` when `system/**` changes. Locally:

```sh
perl -c system/munin/vulubu_
perlcritic system/munin/vulubu_
```
