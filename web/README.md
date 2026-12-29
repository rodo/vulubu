# vulubu — webapp (`web/`)

Webapp progressive (PWA) de vulubu, pour l'iPhone et les navigateurs. Spécification : [docs/pwa.md](../docs/pwa.md), suivi : issue #98.

Vite + TypeScript + React + TanStack Query. La webapp n'a pas de serveur à elle : ce sont des fichiers statiques qui appellent l'API Django (`/api/v1/`) sur la même origine.

## Prérequis

Node **22** (version exacte dans `.node-version`, lue aussi par la CI). Avec [mise](https://mise.jdx.dev/) :

```bash
mise install node@$(cat .node-version)
mise settings add idiomatic_version_file_enable_tools node   # une fois : mise lit alors .node-version
```

## Développement

```bash
cd web
npm ci
npm run dev        # http://localhost:5173
```

Vite renvoie `/api/` et `/media/` vers le serveur Django (`http://localhost:8000` par défaut, `VULUBU_BACKEND=…` pour un autre) : lancer `uv run python manage.py runserver` dans `server/`. Comme en production, webapp et API sont sur la même origine, donc pas de CORS.

## Configuration (au build)

| Variable                | Rôle                                             | Défaut                   |
| ----------------------- | ------------------------------------------------ | ------------------------ |
| `VITE_API_BASE_URL`     | URL de base de l'API                             | `/api/v1` (même origine) |
| `VITE_GOOGLE_CLIENT_ID` | Client ID OAuth **Web** pour la connexion Google | absent : bouton masqué   |

Aucun secret ne doit entrer dans le bundle : tout ce qui est lu au build est public.

## Client API

`src/api/schema.d.ts` est **généré** depuis le schéma OpenAPI du serveur (drf-spectacular) ; ne pas le modifier à la main. Après un changement de l'API :

```bash
npm run gen:api    # lance manage.py spectacular dans ../server (uv)
```

Les routes d'admin (`admin/`) en sont exclues, et le préfixe `/api/v1` est retiré. La CI vérifie que le fichier est à jour.

Le client (`src/api/client.ts`) ajoute à chaque requête l'en-tête `X-Vulubu-Types` (types d'œuvres que la webapp sait afficher) et, une fois connecté, `Authorization`. `unwrap()` rend les données ou lève une `ApiError` (`status`, `code`, `detail`).

## Traductions

L'anglais est la langue source (`src/locales/en.json`), le français une traduction (`src/locales/fr.json`). `npm run i18n:check` vérifie que chaque langue a exactement les clés de l'anglais.

## Vérifications

```bash
npm run lint
npm run format:check
npm run typecheck
npm test           # Vitest, API simulée par MSW
npm run e2e        # Playwright sur le build : WebKit (iPhone) et Chromium
```

Les tests n'appellent jamais le vrai serveur : MSW (unitaires) et `page.route` (Playwright) simulent l'API.

Pour Playwright, installer une fois les navigateurs : `npx playwright install webkit chromium`. WebKit demande des bibliothèques système (`sudo npx playwright install-deps webkit`) ; la CI les installe elle-même.

## Mise en production

Releases `web-vX.Y.Z` publiées par la CI à chaque montée de version de `package.json`, installées à la main sur le serveur : [docs/web-hosting.md](../docs/web-hosting.md).

## Routes réservées

Le serveur garde `/api/`, `/admin/`, `/accounts/`, `/static/`, `/media/`, `/favicon.ico`, `/robots.txt`, `/sitemap.xml`, `/munin/` et `/android` (voir `deploy/nginx/vulubu.nginx`) : la webapp ne les utilise jamais comme routes à elle. Attention, `/android` est un préfixe : `/android-…` est pris aussi.
