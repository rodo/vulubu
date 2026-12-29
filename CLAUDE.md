# vulubu

Application Android pour suivre, noter et partager les livres, films et séries (à lire ou à voir, en cours, lus ou vus), avec son API Django.
Spécifications : `docs/specifications.md`. Modèle de données : `docs/data-model.md`.

## Structure

- `server/` : API Django + DRF (commandes depuis `server/`, avec `uv run python manage.py …`)
- `android/` : modules Gradle `:core`, `:app`, `:admin`
- `web/` : webapp progressive (Vite + TypeScript + React), commandes `npm …` depuis `web/` avec le Node de `web/.node-version` ; spécification `docs/pwa.md`
- `gatling/` : tests de charge
- `system/` : administration du serveur de production (`system/munin/` : sondes Munin), hors CI Android et Python
- `tools/`, `.githooks/`, `.semgrep/`, `.github/workflows/`

## Android debugging

   * Logcat en ligne de commande : `adb logcat -s <TAG>` — filtrer sur un tag précis
   * Voir aussi les crashs : `adb logcat -s <TAG>:D AndroidRuntime:E`

## Rules

   * do not commit on branch main

   * always open a new branch when working on a new feature, using the convention `<type>/<description>` (e.g. `feat/welcome-login`, `fix/signup-cgu`, `chore/upgrade-gradle`)

   * never run `git add -A`, `git add .` or `git commit -a`: only `git add <path>` on the new files you created yourself; for any other file (existing files you modified, files created by someone else), ask before adding it

   * always update `docs/gatling.md` when adding, changing, or removing a Gatling scenario

   * the target URL (`baseUrl`) of Gatling scenarios must always be configurable via system property (e.g. `-DbaseUrl=...`), never hardcoded

   * every pull request that changes the web app's code (`web/`) bumps `version` in `web/package.json` (with `npm version <x.y.z> --no-git-tag-version`, which updates `package-lock.json` too): a minor version per new feature (0.3.0), a patch for a fix (0.3.1). The release workflow publishes `web-vX.Y.Z` on merge only for a new version

   * always update `server/vulubu/android_version.py` before each commit that modifies Android files

   * always include `android/app/version.properties` in commits

   * Android i18n: the source language is **English**. Default `res/values/strings.xml` holds English strings; other locales live in `res/values-fr/`, `res/values-es/`, etc. Never put non-English content in `res/values/`.

   * the site domain and the API base URL are configuration values (`SITE_URL` / `ALLOWED_HOSTS` on the server, `vulubu.apiBaseUrl` on Android, `-DbaseUrl` for Gatling), never hard-coded

   * every constraint of `docs/data-model.md` must exist in the Django migrations (`Meta.constraints`, or `RunSQL` when Django cannot express it); update the document when the schema changes

   * tests never call the real external providers (Open Library, BnF, Google Books, TMDB, OMDb, TVmaze, YouTube, Vimeo, Dailymotion, DATAtourisme): mock them
