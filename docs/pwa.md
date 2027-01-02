# vulubu — Webapp (PWA) pour iPhone et navigateurs

> Statut : **v0.9**, 2027-01-01 (spectacles, 2ᵉ temps de l'étape 9 : page d'un spectacle et ses représentations, ajout d'une représentation, champs vides complétés, représentation de la fiche, `show` annoncé ; OEU-14 à 18). v0.8 : (ordre des types d'œuvres, CPT-7, étape 15). v0.7 : (livres empruntés, FIC-8, étape 14). v0.6 : (prêt d'un livre à un ami, FIC-8, étape 13). Complète [specifications.md](specifications.md), dont elle reprend les identifiants de fonctions (CPT-, OEU-, FIC-, SOC-, BIB-…). Le suivi se fait dans l'issue épique #98 (§ 11).

## 1. Objet

vulubu n'existe que sur Android. Pour toucher les utilisateurs d'iPhone sans écrire ni publier une application iOS, on ajoute une **webapp progressive (PWA)** :

- elle s'ouvre dans Safari, Chrome, Firefox, sur téléphone comme sur ordinateur ;
- sur iPhone, « Partager → Sur l'écran d'accueil » l'installe avec son icône, en plein écran, sans barre du navigateur, comme une app ;
- elle parle à **la même API** que l'app Android (`/api/v1/`), **sans modification du serveur** en dehors de l'hébergement des fichiers statiques (§ 9).

L'app Android reste l'application principale ; la webapp en est un second client, avec les mêmes comptes, les mêmes fiches et les mêmes règles de visibilité (appliquées par le serveur).

### Hors périmètre

- Publication sur l'App Store (une enveloppe Capacitor reste possible plus tard, avec le même code : § 12).
- Application d'admin (`:admin`) : elle reste Android ; l'admin Django reste accessible dans le navigateur.
- Notifications push : l'app Android n'en a pas non plus (décision 28).
- Écriture hors ligne en v1 (§ 7).
- Classements communautaires et top personnel (CLA-3, SOC-5) : les écrans ne sont plus accessibles dans l'app Android (BIB-1).

## 2. Ce que permet une PWA sur iPhone

| Fonction de l'app Android | Dans la PWA (iOS 16.4 et plus) | Conséquence |
|---|---|---|
| Scan du code-barres d'un livre (OEU-3) | ✅ caméra par `getUserMedia` (HTTPS obligatoire), décodage EAN-13 en WebAssembly ; `BarcodeDetector` n'existe pas dans Safari | même règle 978/979 et clé de contrôle |
| Partager une fiche, un lien (Web Share API) | ✅ | |
| Recevoir un lien partagé depuis YouTube… (OEU-12) | ❌ Web Share Target non pris en charge par iOS (✅ sur Android/Chrome) | coller le lien dans le champ « Lien de la vidéo » |
| Synchronisation en arrière-plan (WorkManager) | ❌ ni Background Sync ni Periodic Sync sur iOS | données rechargées à l'ouverture |
| Hors ligne complet (Room) | ⚠️ lecture seule de mes fiches en cache (§ 7) | écriture en ligne seulement en v1 |
| Connexion Google (CPT-5) | ✅ Google Identity Services, avec le **même Client ID Web** que le serveur vérifie déjà (décision 21) | origine à déclarer dans Google Cloud |
| Liens librairies (OEU-9), « Regarder sur… » (OEU-13) | ✅ nouvel onglet | |
| Stockage chiffré des jetons (Keystore) | ⚠️ pas d'équivalent : stockage du navigateur | § 6 |

Particularités d'iOS à connaître :

- Une PWA installée a **son propre stockage**, séparé de Safari : il faut se reconnecter une fois après l'installation.
- Safari efface les données d'un site non visité depuis 7 jours ; une PWA **installée** n'est pas concernée. La webapp invite donc à l'installer (§ 8).
- Tous les navigateurs iOS utilisent WebKit : tester sur Safari couvre Chrome et Firefox pour iOS.

## 3. Architecture

```
┌──────────────────────────┐   HTTPS / JSON (JWT)   ┌────────────────────────────┐
│  App Android (Kotlin)    │ ─────────────────────► │                            │
└──────────────────────────┘                        │   nginx ── API Django      │
┌──────────────────────────┐   même origine         │     │      /api/v1/        │
│  PWA (navigateur, iOS)   │ ─────────────────────► │     └── fichiers statiques │
│  TypeScript · SW · IDB   │ ◄───────────────────── │         de la PWA (/)      │
└──────────────────────────┘   visuels /media/      └────────────────────────────┘
```

- Code dans un nouveau dossier **`web/`** du monorepo, à côté de `android/` et `server/`.
- La PWA est un ensemble de **fichiers statiques** (HTML, JS, CSS, manifeste, service worker), construits en CI et servis par nginx. Aucun processus Node en production.
- **Même origine que l'API** (décision 1) : servie à la racine du domaine du serveur (`SITE_URL`), l'API restant sous `/api/v1/`. Pas de CORS, pas de nouveau certificat, cookies et stockage cohérents. Les chemins `/api/`, `/admin/`, `/accounts/`, `/s/` (pages publiques de partage, issue #126), `/static/` et `/media/` restent au serveur Django et à nginx ; tout le reste revient à la PWA. Un sous-domaine a été écarté : il demandait du CORS et un certificat de plus.
- L'URL de l'API est une **valeur de configuration** lue au build (`VITE_API_BASE_URL`, défaut relatif `/api/v1/`), jamais écrite en dur, comme `vulubu.apiBaseUrl` côté Android.

## 4. Socle technique (décision 2)

| Sujet | Choix |
|---|---|
| Langage | TypeScript (strict) |
| Build | Vite |
| UI | React + routeur côté client ; composants accessibles, thème clair et sombre, mise en page mobile d'abord |
| Données serveur | TanStack Query (cache, rechargement au retour au premier plan, pagination par curseur) |
| Client API | **généré** depuis le schéma OpenAPI de drf-spectacular (`openapi-typescript`), régénéré en CI : un changement de l'API casse la compilation plutôt que l'app |
| PWA | manifeste + service worker générés par `vite-plugin-pwa` (Workbox) |
| Stockage local | IndexedDB (cache de lecture de mes fiches, § 7) |
| Code-barres | décodeur EAN-13 en WebAssembly (`zxing-wasm` ou équivalent), flux caméra par `getUserMedia` |
| i18n | anglais source, français ; mêmes règles que l'app Android (pas de concaténation pour « lu / vu / vue »), complétude vérifiée en CI |
| Tests | Vitest (unitaires), Playwright avec **WebKit** (parcours de bout en bout, au plus près de Safari iOS), API simulée |
| Qualité | ESLint, Prettier, `tsc --noEmit`, Semgrep (déjà en CI) |
| Dépendances | Renovate, mêmes règles que le reste du dépôt |

## 5. Périmètre fonctionnel

Les écrans reprennent ceux de l'app Android (specifications.md § 6.2), adaptés au web. Priorités : **M** pour la première version publique, **S** ensuite.

| Lot | Contenu | Réf. | Prio |
|---|---|---|---|
| W1 | Connexion e-mail, inscription, mot de passe oublié, connexion Google, déconnexion | CPT-1 à 3, CPT-5 | M |
| W2 | « Mes fiches » : liste ou grille, filtres par type et statut, tris et filtres ; détail d'une fiche ; création, modification, suppression ; champs spécifiques par type ; visibilité ; prêt d'un livre à un ami (« Prêter », « Je l'ai récupéré », prêts passés, « Livres prêtés et empruntés » depuis le profil, en deux onglets) | CLA-1, CLA-2, FIC-1 à 8 | M |
| W3 | Ajouter une œuvre : livre (titre, ISBN, **scan**), film, série, vidéo (par lien), saisie manuelle ; éditeur, collection et forme d'un livre | OEU-1 à 6, OEU-9 à 13 | M |
| W4 | Spectacles : recherche titre + ville, écran de saisie, représentations et lieux, saisie prédictive des noms | OEU-14 à 18 | S |
| W5 | Social : fil, page d'une œuvre, page d'un utilisateur, fiche partagée, suivre, ajout rapide, recommandations (envoi et boîte de réception), bloquer, signaler, amis (demandes reçues avec badge sur « Profil », liste de mes amis) | SOC-1 à 4, SOC-8 à 11 | M (fil, œuvre, profil, suivre) / S (le reste) |
| W6 | Bibliographies : liste, recherche, détail, édition, œuvres | BIB-1 à 5 | S |
| W7 | Profil et réglages : pseudo, avatar, bio, visibilité par défaut, langue, export, suppression du compte, « À propos » avec les attributions | CPT-4, CPT-6, § 7 des spécifications | M |
| W8 | Installation et hors ligne : manifeste, icônes, service worker, invitation à installer, cache de lecture, mise à jour | § 7, § 8 | M |

Règles propres au web :

- **En-tête `X-Vulubu-Types`** : la PWA envoie `book,film,series,video,show` sur toutes les requêtes (sans lui, le serveur cache vidéos et spectacles). Si un type n'est pas encore pris en charge par la PWA, elle ne l'annonce pas. Le curseur de synchronisation de mes fiches est gardé avec les types annoncés : s'ils changent, la synchronisation suivante repart de zéro, sinon les fiches d'un type nouvellement annoncé, inchangées depuis le curseur, ne descendraient jamais (comme l'app Android).
- La PWA **n'envoie pas** `X-Vulubu-Version` ni `X-Android-Sdk` : ces statistiques ne concernent que l'app Android publiée (décision 27).
- Les identifiants des fiches (UUID) sont générés par la PWA (`crypto.randomUUID()`), comme par l'app Android : `PUT entries/{uuid}/` reste idempotent.
- Mon statut pour une œuvre (SOC-9, « Dans votre liste ») vient de mes fiches chargées par `entries/?since=` et gardées en cache (§ 7), comme dans l'app Android (décision 24).
- Liens des e-mails (vérification, mot de passe) : inchangés, ils mènent aux pages du serveur (`/accounts/…`), qui proposent ensuite d'ouvrir la webapp.
- Visuels : les URL renvoyées par l'API sont absolues et immuables ; le service worker les garde en cache. Les miniatures de vidéos viennent des plateformes (VIS-6).
- Accessibilité : textes alternatifs des visuels et des notes (« note objective : 4 sur 5 »), navigation au clavier, contraste, respect de la taille de police du système.

## 6. Authentification et jetons

- Connexion par `POST auth/token/` ou `POST auth/google/` ; mêmes réponses et mêmes erreurs que pour l'app Android (`email_not_verified`, `pseudo_required`…).
- Jeton d'accès (15 min) gardé **en mémoire** seulement ; jeton de rafraîchissement (30 jours, avec rotation et liste noire déjà actives côté serveur) gardé dans le stockage du navigateur, pour rester connecté après fermeture.
- Une requête qui reçoit 401 rafraîchit le jeton **une seule fois** (verrou partagé entre requêtes simultanées et entre onglets), puis rejoue la requête ; un rafraîchissement refusé déconnecte.
- Déconnexion : `POST auth/logout/` (liste noire du jeton), puis effacement du stockage local et du cache du service worker.
- Le stockage du navigateur est lisible par un script injecté : la PWA impose une **Content-Security-Policy** stricte (pas de script tiers ni `unsafe-inline`, § 9) et n'insère jamais de HTML venant de l'API (avis, notes partagées et messages affichés comme du texte).
- Le jeton de rafraîchissement reste dans le stockage du navigateur en v1 (décision 3). Évolution possible : un jeton de rafraîchissement en cookie `HttpOnly` `SameSite=Strict`, permis par la même origine ; elle demanderait une route serveur dédiée.
- Connexion Google : Google Identity Services, Client ID **Web** (le même que `GOOGLE_OAUTH_CLIENT_ID`), lu au build (`VITE_GOOGLE_CLIENT_ID`) ; sans lui, le bouton est masqué. L'origine de la webapp doit être déclarée dans les « Origines JavaScript autorisées » du client OAuth (§ 9).

## 7. Hors ligne et données locales

v1, volontairement simple :

- **En ligne d'abord** : toute écriture (fiche, œuvre, recommandation, bibliographie…) passe directement par l'API. Hors ligne, les boutons d'écriture sont désactivés avec un message clair.
- **Lecture hors ligne de mes fiches** : à chaque ouverture, la PWA tire `entries/?since=<curseur>` (puis `&after=`), comme le worker Android, et garde mes fiches et leurs œuvres dans IndexedDB. « Mes fiches » et le détail d'une fiche s'affichent depuis ce cache, puis se mettent à jour.
- Le shell de l'app (HTML, JS, CSS, icônes) est en cache dans le service worker : l'app s'ouvre sans réseau.
- Les visuels de mes fiches sont gardés dans le cache du service worker (taille bornée, les plus anciens purgés).
- À la déconnexion ou à la connexion d'un autre compte, IndexedDB et les caches de données sont effacés.

Plus tard (S) : une file d'écritures hors ligne pour les fiches, vidée **à l'ouverture de l'app et au retour du réseau** (iOS n'a pas de synchronisation en arrière-plan), avec les mêmes règles que l'app Android (specifications.md § 6.3).

## 8. Installation et mises à jour

- Manifeste : nom, nom court, icônes (dont `apple-touch-icon` 180 px, icônes « maskable »), couleurs de thème, `display: standalone`, `start_url` et `scope` à la racine de la webapp.
- iOS n'affiche pas d'invite d'installation : sur Safari iOS non installé, un bandeau discret explique « Partager → Sur l'écran d'accueil » (masquable, ne revient pas avant 30 jours). Sur Android/Chrome, l'invite native (`beforeinstallprompt`) est proposée, avec un lien vers le Play Store pour qui préfère l'app.
- Mises à jour : à chaque déploiement, un nouveau service worker est détecté ; un message « Nouvelle version disponible — Recharger » l'active. Jamais de rechargement forcé pendant une saisie.
- Version de la webapp affichée dans « À propos » (numéro et commit), indépendante de `android/app/version.properties`.

## 9. Hébergement

Les tâches détaillées sont dans l'issue #100. En résumé :

- Build en CI (GitHub Actions), artefact versionné (archive de `web/dist/`) ; déploiement sur le serveur par copie dans un dossier de version et bascule d'un lien symbolique (`current`), retour arrière immédiat.
- nginx : la PWA servie à la racine de `SITE_URL`, les chemins du serveur (`/api/`, `/admin/`, `/accounts/`, `/s/`, `/static/`, `/media/`) inchangés ; repli sur `index.html` pour les routes de la PWA ; `index.html`, `sw.js` et le manifeste jamais mis en cache par le navigateur, les fichiers à empreinte (`assets/*`) en cache `immutable`.
- En-têtes de sécurité : CSP stricte (`connect-src 'self'`, `img-src` élargi aux miniatures des plateformes vidéo et à Google pour la connexion), `X-Content-Type-Options`, `Referrer-Policy`, `Permissions-Policy` (`camera=(self)`), HSTS.
- Le service worker exclut `/api/`, `/admin/`, `/accounts/`, `/s/` de son repli de navigation, pour que l'admin Django, les liens des e-mails et les pages de partage restent servis par le serveur.
- Côté Django : rien à changer avec la même origine (`ALLOWED_HOSTS`, `SITE_URL` inchangés).
- Google Cloud : ajouter l'origine aux « Origines JavaScript autorisées » du client OAuth Web.
- Procédure et configuration nginx versionnées dans le dépôt (`deploy/`), documentées dans `docs/web-hosting.md`.

## 10. Qualité, tests et CI

- Nouveau workflow `web.yml` (push `main` et PR sur `web/**`) : installation avec cache, lint, `tsc`, tests unitaires, build, Playwright WebKit et Chromium, vérification que le client API généré est à jour avec le schéma OpenAPI du serveur.
- Les tests n'appellent jamais le vrai serveur ni les fournisseurs : API simulée (MSW ou équivalent).
- Le scan est testé avec des images de codes-barres (EAN-13 valide, invalide, code non livre).
- Recette manuelle sur un **vrai iPhone** avant la première ouverture publique : installation, connexion e-mail et Google, scan, ajout et modification d'une fiche, lecture hors ligne, mise à jour.
- Gatling : pas de scénario nouveau, la webapp appelle les mêmes routes.

## 11. Étapes et issues

| Étape | Contenu | Issue |
|---|---|---|
| Épique | suivi de l'ensemble | #98 |
| 1 | Socle `web/`, client API généré, i18n, CI | #99 |
| 2 | Hébergement de la webapp (nginx, déploiement, en-têtes, Google) | #100 |
| 3 | Connexion et comptes (W1) | #101 |
| 4 | Mes fiches et formulaire de fiche (W2) | #102 |
| 5 | Ajouter une œuvre, scan compris (W3) | #103 |
| 6 | Social : fil, œuvre, profils, recommandations (W5) | #104 |
| 7 | Profil, réglages, RGPD, À propos (W7) | #105 |
| 8 | Installation, service worker, lecture hors ligne (W8) | #106 |
| 9 | Spectacles (W4), en deux temps : (1) recherche titre + ville et formulaire du spectacle (lieux créés sur place, saisie prédictive, pré-remplissage DATAtourisme), masqués tant que la PWA n'annonce pas `show` ; (2) page de l'œuvre avec ses représentations (aussi sur le détail de ma fiche et la fiche partagée), « Ajouter une représentation » (`/works/:id/performances/new`) et « Compléter le spectacle » (`/works/:id/show-details`, champs vides seulement, si le spectacle est dans ma liste ; « Signaler une information erronée » sinon), en ligne, choix de la représentation dans la fiche (une représentation passée propose sa date comme date de fin), `show` annoncé dans `X-Vulubu-Types`, carrousel et réglage à 5 types | #107 |
| 10 | Bibliographies (W6) | #108 |
| 11 | Amis et demandes d'ami (W5, SOC-11) | #123 |
| 12 | Types d'œuvres de mon vulubu : carrousel du premier lancement, réglage du profil, listes filtrées ; sans les spectacles, gardés tels que choisis sur Android (CPT-7, décision 37 de la spec) | #146 |
| 13 | Prêt d'un livre à un ami : « Prêter » (liste de mes amis) et « Je l'ai récupéré » sur le détail d'une fiche de livre, prêts passés, page « Livres prêtés » (`/profile/lent-books`, en cours puis rendus) tirée de mes fiches en cache ; en ligne seulement, comme toute écriture de la webapp (FIC-8) | #160 |
| 14 | Livres empruntés : « Prêté par &lt;pseudo&gt; depuis le &lt;date&gt; » sur le détail de ma fiche d'un livre qu'un ami m'a prêté, page « Livres empruntés » (`/profile/borrowed-books`, en cours puis rendus, `me/borrowed/`) ; un livre sans fiche ouvre l'œuvre et propose « + à lire » (FIC-8) | #170 |
| 15 | Ordre des types d'œuvres : réglage du profil (poignée à glisser, « Monter » / « Descendre »), boutons de « Mes fiches », onglets du fil et de la page d'un utilisateur et choix du type à l'ajout dans mon ordre, le premier choisi par défaut à l'ajout ; les spectacles gardent leur place dans l'ordre enregistré (CPT-7, décision 39) | #166 |
| 16 | Visionnages : « J'ai regardé sur… » et derniers visionnages (le mien, à supprimer, puis ceux de mes amis, puis les autres) sur la page d'un film ou d'une série ; champ plateforme sous le support *streaming* du formulaire de fiche, qui ajoute un visionnage à l'enregistrement ; en ligne seulement (SOC-13) | #139 |
| 17 | Prêts et emprunts réunis : un seul lien « Livres prêtés et empruntés » du profil vers `/profile/loans`, onglets « Emprunts » (par défaut) puis « Prêts » (`?tab=lent`) ; les anciennes adresses `/profile/lent-books` et `/profile/borrowed-books` mènent à leur onglet (FIC-8, écran 18) | — |

Première version publique : étapes 1 à 8. Les étapes 9 et 10 suivent.

## 12. Décisions

| # | Date | Sujet | Décision |
|---|---|---|---|
| 1 | 2026-12-29 | Domaine | La webapp est servie à la **racine du domaine** du serveur, même origine que l'API : pas de CORS ni de certificat de plus, rien à changer dans Django (§ 3, § 9) |
| 2 | 2026-12-29 | Socle | **Vite + TypeScript + React + TanStack Query** (§ 4) |
| 3 | 2026-12-29 | Jeton de rafraîchissement | Dans le **stockage du navigateur** en v1, protégé par une CSP stricte ; un cookie `HttpOnly` reste possible plus tard, avec une route serveur dédiée (§ 6) |

## 13. Questions ouvertes

1. Plus tard : enveloppe Capacitor pour l'App Store si la PWA trouve son public (même code, compte Apple Developer et Mac ou CI macOS nécessaires).
