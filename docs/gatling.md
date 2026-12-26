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

Charge : 100 utilisateurs arrivés en 10 secondes.

Seuils (la simulation échoue au-delà) : **0 % d'échecs**, **p95 < 300 ms** (specifications.md § 7).

## En CI

`.github/workflows/gatling.yml` ne tourne que sur une pull request qui modifie le serveur (`server/**`) ou un scénario (`gatling/**`), hors fichiers Markdown : pas pour un changement limité à la CI, à l'app Android ou à la documentation. Il démarre PostgreSQL et le serveur Django (`runserver`), charge la fixture `test_data` si elle existe, lance `CiSimulation`, puis publie le résultat (succès, échecs, moyenne, p95, p99) dans un commentaire épinglé sur la pull request.

## Règle

Toute simulation ajoutée, modifiée ou supprimée est documentée ici dans la même pull request (règle de `CLAUDE.md`).
