# Semgrep

[Semgrep](https://semgrep.dev) analyse le code statiquement avec les règles du projet, dans `.semgrep/` :

| Fichier | Règles |
| --- | --- |
| `xss.yml` | XSS côté Django : `|safe` dans les templates, `mark_safe`, `json.dumps` dans le contexte, `innerHTML` (reprises de batosurlo) |
| `config.yml` | domaine du site écrit en dur dans `server/` ; clé d'un fournisseur (Google Books, TMDB, OMDb) écrite en dur |

L'image `semgrep/semgrep` et `actions/checkout` sont épinglées par SHA (mises à jour par Renovate).
Les chemins exclus sont listés dans `.semgrepignore` (Android, Gatling, docs, venv, migrations…).

## Comportement en CI (`.github/workflows/semgrep.yml`)

- **Pull request** : seuls les résultats *introduits par la PR* font échouer le job (`--baseline-commit` = commit de base de la PR).
- **Push sur `main`** / lancement manuel : scan complet, non bloquant, pour suivre la dette.

## Lancer en local

```bash
uvx semgrep scan --config .semgrep/ --metrics=off
# avec les rulesets publics :
uvx semgrep scan --config .semgrep/ --config p/django --config p/python --metrics=off
```

## Faux positifs

Ajouter un commentaire `nosemgrep: <rule-id>` sur la ligne concernée, avec une justification.
