# vulubu

Suivre, noter et partager les **livres**, **films** et **séries** : à lire ou à voir, en cours, lus ou vus. Une application Android et son API Django.

- Spécifications : [docs/specifications.md](docs/specifications.md)
- Modèle de données : [docs/data-model.md](docs/data-model.md)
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
createdb vulubu
export DJANGO_SECRET_KEY=... DB_USER=... DB_PASSWORD=...   # voir deploy/.env.example
uv run python manage.py migrate
uv run python manage.py runserver
```

Toutes les valeurs propres à une machine (secret, base, domaine, clés des fournisseurs) viennent de
l'environnement : la liste est dans [deploy/.env.example](deploy/.env.example).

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
