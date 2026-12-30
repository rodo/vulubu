# Tests de charge (Gatling)

Scénarios [Gatling](https://gatling.io/) (Java/Maven) dans `gatling/`.

## Prérequis

- Java 17+
- Maven 3.8+

## Lancer

```bash
cd gatling
mvn gatling:test -DbaseUrl=http://localhost:8000
```

L'URL cible est **toujours** passée par `-DbaseUrl=…`, jamais écrite en dur dans une simulation. Sans elle, la valeur par défaut est `http://localhost:8000`.

Le rapport HTML est écrit dans `gatling/target/gatling/<simulation>-<date>/index.html`.

## Simulations

| Simulation | Lancée par la CI | Contenu |
|---|---|---|
| `vulubu.CiSimulation` | oui (simulation par défaut du `pom.xml`) | voir ci-dessous |

### `CiSimulation`

Scénario **App start** : ce que fait l'app au démarrage, sans compte.

| Requête | Vérification |
|---|---|
| `GET /api/v1/health/` | 200, `status = ok` |
| `GET /api/v1/app/version/` | 200, champs `latest_build` et `latest_version` présents |

Scénario **Browse catalogue** : un utilisateur connecté consulte son profil, puis une œuvre de chaque type.

| Requête | Vérification |
|---|---|
| `GET /api/v1/me/` | 200, champ `pseudo` présent |
| `GET /api/v1/works/{id}/` (livre, film, série de la fixture) | 200, champ `details` présent |

Scénario **Sync entries** : un utilisateur connecté crée une fiche (identifiant tiré au hasard, comme l'app), la renvoie modifiée, puis tire ses modifications récentes, comme le worker de synchronisation.

| Requête | Vérification |
|---|---|
| `PUT /api/v1/entries/{id}/` (création, livre de la fixture) | 201, `work.id` est le livre de la fixture |
| `PUT /api/v1/entries/{id}/` (remplacement) | 200, `rating_objective = 5` |
| `GET /api/v1/entries/?since=<maintenant>` | 200, champ `cursor` présent |

Les utilisateurs virtuels partagent le compte de la fixture : la synchronisation de chacun renvoie aussi les fiches écrites par les autres dans la minute de recouvrement (`since` moins une minute), ce qui charge la route plus qu'un vrai utilisateur. Sur une base réelle, ce scénario laisse des fiches du compte de test (tag `gatling`).

Scénario **Social reads** (lots L3 et L4) : les lectures où s'applique la règle de visibilité (`EXISTS` sur les amitiés, décision 34), le badge des demandes d'ami que les apps interrogent régulièrement, et les classements communautaires.

| Requête | Vérification |
|---|---|
| `GET /api/v1/me/` | 200, `pseudo` gardé pour la suite |
| `GET /api/v1/feed/` | 200, champ `results` présent |
| `GET /api/v1/works/{id}/entries/` (livre de la fixture) | 200, champ `results` présent |
| `GET /api/v1/users/{pseudo}/` (le compte de la fixture) | 200, `is_me = true` |
| `GET /api/v1/me/friend-requests/count/` | 200, champ `pending` présent |
| `GET /api/v1/rankings/?type=book&period=year&by=objective` | 200, une liste |
| `GET /api/v1/rankings/?type=film&period=all&by=count` | 200, une liste |
| `GET /api/v1/rankings/?type=series&period=month&by=personal` | 200, une liste |

Les classements sont gardés en cache 10 minutes par le serveur : la première requête de chaque combinaison mesure l'agrégation, les suivantes le cache.

Le jeton est obtenu **une seule fois**, avant la charge (`before()`), avec le compte de la fixture `test_data` (`server/catalog/fixtures/test_data.json`). Le hachage des mots de passe est volontairement lent, et l'objectif de p95 porte sur les routes de lecture (specifications.md § 7). Compte et mot de passe se changent avec `-Demail=…` et `-Dpassword=…`. Sans la fixture, la simulation s'arrête avant la charge avec « Login failed ».

`works/lookup` n'est pas testé ici : il appellerait les vrais fournisseurs (Open Library, TVmaze…).

Charge : 100 utilisateurs arrivés en 10 secondes pour *App start* et *Browse catalogue*, 30 pour *Sync entries* et 20 pour *Social reads* (les écritures sont bien plus rares que les lectures). Le serveur de la CI est `runserver`, un thread et une connexion PostgreSQL par requête en cours : au-delà, la limite de connexions de PostgreSQL (100 par défaut) est atteinte.

En local, sans toucher à sa base de développement : `uv run python manage.py testserver test_data --addrport 127.0.0.1:8011` (base de test jetable avec la fixture), puis `mvn gatling:test -DbaseUrl=http://127.0.0.1:8011`.

Seuils (la simulation échoue au-delà) : **0 % d'échecs**, **p95 < 300 ms** (specifications.md § 7).

## En CI

`.github/workflows/gatling.yml` ne tourne que sur une pull request qui modifie le serveur (`server/**`) ou un scénario (`gatling/**`), hors fichiers Markdown : pas pour un changement limité à la CI, à l'app Android ou à la documentation. Il démarre PostgreSQL et le serveur Django (`runserver`), charge la fixture `test_data` si elle existe, lance `CiSimulation`, puis publie le résultat (succès, échecs, moyenne, p95, p99) dans un commentaire épinglé sur la pull request.

## Règle

Toute simulation ajoutée, modifiée ou supprimée est documentée ici dans la même pull request (règle de `CLAUDE.md`).
