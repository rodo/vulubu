# vulubu

Suivre, noter et partager les **livres**, **films** et **séries** : à lire ou à voir, en cours, lus ou vus. Une application Android et son API Django.

- Spécifications : [docs/specifications.md](docs/specifications.md)
- Modèle de données : [docs/data-model.md](docs/data-model.md)
- Webapp (PWA) pour l'iPhone et les navigateurs : [docs/pwa.md](docs/pwa.md), code et commandes dans [web/README.md](web/README.md)
- Tests de charge : [docs/gatling.md](docs/gatling.md) · Analyse statique : [docs/semgrep.md](docs/semgrep.md)

## Relire les textes et les traductions

Pas besoin d'être développeur pour améliorer les textes de l'application : ils sont rangés dans des fichiers
`strings.xml` (un par langue, l'anglais servant de référence) que l'on peut modifier directement depuis GitHub.
Le guide [docs/traductions.md](docs/traductions.md) explique où se trouvent ces fichiers, comment proposer une
correction et les quelques pièges à éviter (apostrophes, marqueurs comme `%d`, pluriels).

## Mise en place du dépôt

```bash
git config core.hooksPath .githooks   # active le hook pre-commit
```

Le hook interdit les commits sur `main`, vérifie l'alignement des versions Android
(`android/app/version.properties` ↔ `server/vulubu/android_version.py`) et la complétude des traductions Android.

## Serveur (`server/`)

Prérequis : Python 3.12, [uv](https://docs.astral.sh/uv/), PostgreSQL (18 en production et en CI).

```bash
cd server
uv sync
cp vulubu/settings.dist.py vulubu/settings.py   # non commité
createdb vulubu                                 # voir « Prérequis de la base de données » ci-dessous
export DJANGO_SECRET_KEY=... DB_USER=... DB_PASSWORD=...   # voir deploy/.env.example
uv run python manage.py migrate
uv run python manage.py runserver
```

Toutes les valeurs propres à une machine (secret, base, domaine, clés des fournisseurs) viennent de
l'environnement : la liste est dans [deploy/.env.example](deploy/.env.example).

### Prérequis de la base de données

À faire une fois, **avant le premier `migrate`**, en développement comme en production.

| Prérequis | Pourquoi |
|---|---|
| PostgreSQL **18** | `uuidv7()` sert de valeur par défaut aux identifiants des œuvres |
| modules *contrib* de PostgreSQL | fournissent les extensions ci-dessous (inclus dans le paquet `postgresql-18` de Debian et d'Ubuntu, et dans l'image Docker officielle) |
| extension **`pg_trgm`** | recherche approchée sur les titres du catalogue |
| extension **`unaccent`** | recherche sans tenir compte des accents (recherche des bibliographies, issue #64) |
| un rôle propriétaire de la base, avec `CREATEDB` | `manage.py test` crée et détruit la base `test_<nom>` |

Les deux extensions sont *trusted* (PostgreSQL 13 et plus) : le propriétaire de la base peut les créer
lui-même, et la migration du catalogue crée `pg_trgm` si elle manque. Pour ne dépendre d'aucun droit au
moment des migrations, un superutilisateur les installe dans la base et dans `template1`. Les bases créées
ensuite, dont celle des tests, en héritent :

```bash
sudo -u postgres createuser --createdb vulubu
sudo -u postgres createdb --owner vulubu vulubu
for db in vulubu template1; do
  sudo -u postgres psql -d "$db" -c 'CREATE EXTENSION IF NOT EXISTS pg_trgm' -c 'CREATE EXTENSION IF NOT EXISTS unaccent'
done
psql -d vulubu -c '\dx'   # vérifier : pg_trgm et unaccent sont listées
```

| Commande | Rôle |
|---|---|
| `uv run python manage.py test` | tests (la base de test est créée et détruite automatiquement) |
| `uv run coverage run manage.py test --parallel auto && uv run coverage combine && uv run coverage report` | tests avec couverture, comme la CI |
| `uv run python manage.py makemessages -l fr --ignore=.venv` | extraire les chaînes à traduire |
| `uv run python manage.py compilemessages --ignore=.venv` | compiler les traductions |
| `uv add <paquet>` puis `uv export --no-dev --no-hashes -o requirements.txt` | ajouter une dépendance (la CI installe `requirements*.txt`) |

Routes disponibles (lot L0) : `GET /api/v1/health/`, `GET /api/v1/app/version/`, `/admin/`.

## Android (`android/`)

Prérequis : JDK 21, SDK Android (plateforme 37.1, téléchargée par Gradle au besoin).

```bash
cd android
./gradlew :app:assembleDebug                # incrémente build et patch de version.properties
./gradlew :app:assembleDebug -PskipVersionBump
./gradlew :core:testDebugUnitTest :app:testDebugUnitTest :admin:testDebugUnitTest
./gradlew :app:testDebugUnitTest -Ppartition=nav     # tests de navigation (Robolectric) seuls
./gradlew :app:jacocoTestReport
./gradlew :app:ktlintCheck :core:ktlintCheck :admin:ktlintCheck   # ktlintFormat pour corriger
./gradlew :app:lintDebug :admin:lintDebug
```

L'URL de l'API est la propriété Gradle `vulubu.apiBaseUrl` (par défaut `https://vulubu.quiedeville.org/api/v1/`).
Pour viser un serveur local depuis l'émulateur, ajouter dans `android/local.properties` :

```properties
vulubu.apiBaseUrl=http://10.0.2.2:8000/api/v1/
```

## Tests de charge (`gatling/`)

```bash
cd gatling
mvn gatling:test -DbaseUrl=http://localhost:8000
```

## CI

| Workflow | Rôle |
|---|---|
| `tests.yml` | tests Django + couverture (PostgreSQL 18) |
| `android.yml` | traductions, build, tests, couverture JaCoCo, ktlint, lint ; tests de navigation à part ; jobs sautés (*skipped*) sur une PR qui ne touche pas `android/` |
| `semgrep.yml` | règles maison `.semgrep/` (pas lancé si seuls `docs/`, des `.md` ou `system/` changent) |
| `gatling.yml` | tests de charge sur chaque PR serveur |
| `release.yml` | tag et release GitHub à partir de `version.properties` |

Les dépendances sont mises à jour par Renovate, le mardi matin.
