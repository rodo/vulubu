# Publication sur le Play Store

Critère de fin du lot L4 : l'app `:app` est publiée sur le Play Store.
L'app d'admin (`:admin`) n'y va pas : elle reste distribuée par Firebase
App Distribution au groupe `staff` (voir [distribution.md](distribution.md)).

## 1. Connexion Google (CPT-5), une fois

Dans le projet Google Cloud, page *Google Auth Platform* (ou *APIs & Services → OAuth consent screen*) :

1. **Branding et Audience** : application externe. Tant qu'elle est en mode *Testing*, seuls
   les *test users* peuvent se connecter avec Google : la passer **In production** avant
   l'ouverture. Les seuls accès demandés (`openid`, `email`, `profile`) n'exigent pas de vérification.
2. **Clients** :

   | Client | Type | Nom de paquet | SHA-1 |
   |---|---|---|---|
   | vulubu web | Web application | — | — |
   | vulubu debug | Android | `org.quiedeville.vulubu.debug` | clé debug (`./gradlew :app:signingReport`, variante `debug`) |
   | vulubu release | Android | `org.quiedeville.vulubu` | clé de release, puis clé *App signing* de Play (étape 4) |

   La console refuse deux clients Android avec le même nom de paquet : c'est pourquoi la
   version debug a son propre paquet (`applicationIdSuffix ".debug"`).
3. Le **Client ID du client Web** est une valeur de configuration, jamais écrite dans le code :

   | Où | Nom |
   |---|---|
   | serveur (environnement) | `GOOGLE_OAUTH_CLIENT_ID` |
   | app, build local (`-P`, `gradle.properties` ou `local.properties`) | `vulubu.googleClientId` |
   | GitHub, variable de dépôt (pas un secret) | `VULUBU_GOOGLE_CLIENT_ID` |

   Sans cette valeur, le serveur répond 404 sur `auth/google/` et l'app n'affiche pas le
   bouton « Continuer avec Google ».

## 2. Pages publiques demandées par Google Play

Servies par Django, en français ou en anglais (`?lang=fr|en`, sinon la langue du navigateur) :

| Page | URL |
|---|---|
| Politique de confidentialité | `<SITE_URL>/accounts/privacy/` |
| Suppression du compte | `<SITE_URL>/accounts/delete/` |

Définir `CONTACT_EMAIL` dans l'environnement du serveur : l'adresse apparaît sur les deux pages
(Google Play exige un moyen de contact pour demander la suppression sans l'app).

## 3. Le bundle signé (AAB)

Onglet *Actions* → **Play Store bundle** → *Run workflow*, sur `main`. Le workflow
`.github/workflows/play-bundle.yml` construit `app-release.aab`, signé avec la clé de release
(les mêmes secrets que la bêta : `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD`), avec la variable `VULUBU_GOOGLE_CLIENT_ID` (obligatoire) et
`VULUBU_API_BASE_URL` (facultative). Le fichier est un artefact du run, gardé 7 jours.

Le build ne change pas les numéros de version : incrémenter `android/app/version.properties`
avant chaque envoi (le Play Store refuse un `versionCode` déjà publié).

## 4. Play Console, la première fois

1. Créer l'application : nom « vulubu », langue par défaut français, application gratuite.
2. **App integrity → App signing** : laisser Google gérer la clé de signature (*Play App Signing*) ;
   la clé de release devient la **clé d'importation**. Copier ensuite le **SHA-1 de la clé de
   signature de l'application** dans le client OAuth Android « vulubu release » (étape 1) : les
   installations venues du Play Store sont signées par Google, pas par la clé de release.
   Si des bêtas signées avec la clé de release doivent continuer en parallèle, il leur faudra
   un autre nom de paquet (par exemple `.beta`) et leur propre client OAuth.
3. **Fiche du Play Store** : description courte (80 caractères au plus), description complète,
   icône 512 × 512, image de présentation 1024 × 500, au moins deux captures d'écran de téléphone.
4. **Contenu de l'application** :
   - Politique de confidentialité : l'URL de l'étape 2.
   - Accès aux applications : la connexion est nécessaire ; fournir un compte de test (e-mail
     vérifié et mot de passe) aux examinateurs.
   - Annonces : aucune.
   - Classification du contenu : questionnaire (pas de contenu sensible ; les utilisateurs
     peuvent partager du texte et se bloquer ou se signaler).
   - Public cible : adultes (18 ans et plus) ou 13 ans et plus, au choix de l'éditeur.
   - **Sécurité des données** (voir ci-dessous).
   - Suppression du compte : l'URL de l'étape 2 ; la suppression se fait aussi dans l'app.
5. **Tests** : un test interne d'abord, puis, pour un compte développeur personnel récent, le
   test fermé exigé par Google (12 testeurs pendant 14 jours) avant la production.

### Sécurité des données (réponses)

| Question | Réponse |
|---|---|
| Collecte ou partage de données | Collecte : oui. Partage avec des tiers : non |
| Chiffrement en transit | Oui (HTTPS) |
| Suppression à la demande | Oui, dans l'app (Profil) et par la page de suppression |
| Informations personnelles | Adresse e-mail ; identifiants utilisateur (pseudo) ; collectées pour le compte et les fonctions de l'app |
| Photos | Avatar, facultatif |
| Contenu généré par l'utilisateur | Fiches, avis, notes partagées, citations, étiquettes ; pour les fonctions de l'app |
| Activité dans l'app | Interactions sociales (abonnements, blocages, signalements) ; pour les fonctions de l'app |
| Publicité, analyse d'audience | Aucune |

## Versions

L'app suit `android/app/version.properties`, gardé aligné avec
`server/vulubu/android_version.py` (version annoncée par `GET /api/v1/app/version/`).
