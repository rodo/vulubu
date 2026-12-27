# Distribution en bêta fermée (Firebase App Distribution)

Critère de fin du lot L3 : l'app et l'app d'admin sont distribuées en bêta fermée.
Le workflow `.github/workflows/distribute.yml` construit les APK **release signés**
de `:app` et `:admin` et les envoie à Firebase App Distribution. Il se lance
à la main (onglet *Actions* → *Beta distribution* → *Run workflow*), sur la branche
voulue (en général `main`), avec des notes de version facultatives.

## Mise en place (une fois)

1. Dans la console Firebase, créer un projet, puis y déclarer deux applications
   Android : `org.quiedeville.vulubu` et `org.quiedeville.vulubu.admin`.
   Pas besoin de `google-services.json` : l'app n'embarque aucun SDK Firebase.
2. Dans *App Distribution*, créer les groupes de testeurs `beta` (l'app) et
   `staff` (l'app d'admin) et y inviter les testeurs.
3. Dans Google Cloud (même projet), créer un compte de service avec le rôle
   *Firebase App Distribution Admin* et télécharger sa clé JSON.
4. Créer une clé de signature release (si elle n'existe pas encore) :
   `keytool -genkeypair -v -keystore release.jks -alias vulubu -keyalg RSA -keysize 4096 -validity 10000`.
   **La garder hors du dépôt** : la même clé doit signer toutes les versions.

## Secrets GitHub (Settings → Secrets and variables → Actions)

| Secret | Contenu |
|---|---|
| `KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `KEYSTORE_PASSWORD` | mot de passe du keystore |
| `KEY_ALIAS` | alias de la clé (ex. `vulubu`) |
| `KEY_PASSWORD` | mot de passe de la clé (facultatif : celui du keystore sinon) |
| `FIREBASE_SERVICE_ACCOUNT` | contenu JSON de la clé du compte de service |
| `FIREBASE_APP_ID_APP` | ID d'application Firebase de l'app (`1:…:android:…`) |
| `FIREBASE_APP_ID_ADMIN` | ID d'application Firebase de l'app d'admin |

Variables facultatives (pas des secrets) : `FIREBASE_TESTER_GROUPS_APP`
(défaut `beta`), `FIREBASE_TESTER_GROUPS_ADMIN` (défaut `staff`),
`VULUBU_API_BASE_URL` (défaut : l'URL de `android/app/build.gradle.kts`) et
`VULUBU_GOOGLE_CLIENT_ID` (Client ID OAuth Web ; sans lui, pas de connexion Google,
voir [play-store.md](play-store.md)).

Sans ces secrets, le workflow s'arrête tout de suite avec une erreur explicite.

## Versions

Le workflow ne change pas les numéros de version (`-PskipVersionBump`) : chaque
distribution publie la version de `android/app/version.properties` et
`android/admin/version.properties`. Incrémenter le build avant chaque nouvelle
distribution, pour que les testeurs voient passer une nouvelle version.
