# vulubu — Spécifications

> Statut : **v0.43**, 2027-01-02. Livres, films, séries, vidéos et spectacles ; bibliographies ; webapp (PWA) en cours, spécifiée dans [pwa.md](pwa.md). Plus de question ouverte. Les décisions prises sont en § 11, l'historique des versions en § 12 (versions précédentes archivées dans [specifications-history/](specifications-history/)).

## 1. Objet

vulubu est une application Android qui sert à **suivre ses livres, films et séries** à toutes les étapes : ceux qu'on veut **lire ou voir**, ceux qu'on a **en cours**, et ceux qu'on a **lus ou vus** (ou abandonnés), à les noter et les classer, et à partager ces fiches avec d'autres utilisateurs.

- La liste « à lire / à voir » fait partie du cœur de l'application, au même titre que les œuvres finies : ajouter une œuvre, c'est d'abord la mettre dans cette liste, puis la faire avancer jusqu'à *fini*.

- Les trois types d'œuvres sont gérés **de la même façon**. Pour chaque œuvre, l'utilisateur remplit une **fiche** : l'œuvre, son statut (à lire ou à voir, en cours, fini, abandonné) et, s'il le souhaite, la date à laquelle il l'a finie, **deux notes** (une note objective et une note personnelle), un **avis**, visible de lui seul, et une **note partagée**, visible de ceux qui peuvent voir la fiche.
- Chaque type d'œuvre a ses **caractéristiques propres** (ISBN et auteurs pour un livre, réalisateur et durée pour un film, saisons pour une série…), décrites en § 3.2.
- Le **visuel de l'œuvre** (couverture d'un livre, affiche d'un film ou d'une série) est **récupéré en ligne par le serveur**, dans une base adaptée à chaque type. Il est stocké une seule fois par œuvre et partagé entre tous les utilisateurs. L'application le garde en cache local.
- Les données sont synchronisées avec une **API sur un serveur en ligne**, ce qui permet de voir les fiches des autres utilisateurs.

Vocabulaire du document :

| Terme | Sens |
|---|---|
| œuvre | un livre, un film, une série, une vidéo ou un spectacle du catalogue partagé (`Work`) |
| type | `book`, `film`, `series`, `video` ou `show` |
| spectacle | une pièce de théâtre, un concert, un ballet, un opéra… : **une seule œuvre pour toutes ses représentations**, tournée comprise (`show`) |
| représentation | une date (facultative) d'un spectacle dans un **lieu** (`Performance`) ; un spectacle en a au moins une |
| lieu | l'endroit où se donne une représentation, avec son nom (« Le Quartz », « Brest Arena ») et son adresse (`Venue`) ; partagé entre spectacles |
| genre de spectacle | théâtre, concert, danse, opéra… (`kind`), distinct des `genres` du tronc commun |
| fiche | ce qu'un utilisateur écrit sur une œuvre : statut, date, notes, avis, note partagée (`Entry`) |
| avis | texte libre d'une fiche, **visible de son seul auteur** |
| note partagée | texte libre d'une fiche, visible de ceux qui peuvent voir la fiche (ses amis ou tout le monde, selon sa visibilité) |
| visuel | la couverture d'un livre, l'affiche d'un film ou d'une série (`Artwork`), ou la miniature d'une vidéo (lien vers la plateforme, jamais stockée) |

### Hors périmètre (v1)

- Application iOS native. Les utilisateurs d'iPhone passent par la **webapp progressive** (`web/`), spécifiée à part dans [pwa.md](pwa.md) (issue #98). Le serveur n'expose par ailleurs qu'une page publique minimale et l'admin Django. L'administration courante passe par l'app Android d'admin (§ 6.4).
- Autres plateformes vidéo que YouTube, Vimeo et Dailymotion (PeerTube, Twitch…).
- Autres types d'œuvres (jeux vidéo, BD en tant que type distinct, albums de musique, podcasts). Le modèle doit permettre d'en ajouter un sans refonte.
- Fiche par épisode ou par saison d'une série : une série a une seule œuvre et une fiche par visionnage, avec les saisons vues (FIC-7).
- Publicité, abonnement payant ou toute autre exploitation commerciale : vulubu est **gratuit et sans publicité** (condition d'usage de TMDB, § 7).
- Vente par vulubu, liens d'affiliation, « où regarder » (plateformes de streaming). Les liens vers les librairies indépendantes (OEU-9) sont de simples liens, sans commission ni suivi.
- Messagerie entre utilisateurs (une recommandation, SOC-10, porte un court message mais n'ouvre pas de conversation).
- Import Goodreads / Babelio / Letterboxd / TV Time (envisagé en v2).
- Spectacles : billetterie et achat de places, agenda ou carte des spectacles à venir, rappels avant une représentation, sources d'événements autres que DATAtourisme (OpenAgenda, agendas des villes).

## 2. Architecture générale

```
┌──────────────────────┐    HTTPS / JSON (JWT)    ┌────────────────────────────┐
│  App Android (Kotlin)│ ───────────────────────► │  API Django + DRF          │
│  Compose · Room      │ ◄─────────────────────── │  PostgreSQL · procrastinate│
│  WorkManager · Coil  │   images (visuels)       │  visuels sur disque local  │
└──────────────────────┘                          └──────────────┬─────────────┘
┌──────────────────────┐   /api/v1/admin/ (staff)                │
│  App Android :admin  │ ────────────────────────────────────────┤
└──────────────────────┘                                         │ HTTP
                          ┌──────────────────────────────────────┼──────────────────────────┐
                          │ Livres                │ Films                 │ Séries            │
                          │ Open Library          │ TMDB                  │ TMDB              │
                          │ Google Books (repli)  │ OMDb (repli)          │ TVmaze (repli)    │
                          └─────────────────────────────────────────────────────────────────┘
```

Monorepo, sur le modèle de batosurlo :

```
vulubu/
├── android/            # projet Gradle : modules :core, :app et :admin
├── server/             # projet Django (manage.py, pyproject.toml, requirements*.txt, apps, locale/)
├── web/                # webapp progressive (Vite, TypeScript, React) : docs/pwa.md
├── gatling/            # tests de charge (Java/Maven)
├── docs/               # specifications.md, api.md, gatling.md, semgrep.md
├── tools/              # check_android_strings.py, scripts divers
├── .github/workflows/  # tests.yml, android.yml, web.yml, semgrep.yml, gatling.yml, release.yml
├── .githooks/          # pre-commit
├── .semgrep/           # règles maison
└── renovate.json
```

## 3. Fonctionnalités

Priorités : **M** = indispensable en v1, **S** = souhaitable en v1, **C** = plus tard.

### 3.1 Compte

| ID | Fonction | Prio |
|---|---|---|
| CPT-1 | Inscription par e-mail et mot de passe, avec vérification de l'e-mail | M |
| CPT-2 | Connexion et déconnexion, session conservée (JWT access + refresh) | M |
| CPT-3 | Mot de passe oublié (lien par e-mail) | M |
| CPT-4 | Profil : pseudo unique, avatar, courte bio, visibilité par défaut des fiches | M |
| CPT-5 | Connexion Google (Credential Manager) : un premier passage crée le compte après le choix d'un pseudo, ou le relie au compte qui a la même adresse e-mail (décision 21) | S |
| CPT-6 | Export de ses données (JSON) et suppression du compte (RGPD) | M |
| CPT-7 | **Types d'œuvres de mon vulubu** (issue #146) : je choisis les types que je gère (livres, films, séries, vidéos, spectacles), au moins un, dans mes réglages ou au premier lancement (carrousel, écran 17). Un type retiré disparaît de toutes mes listes (mes fiches, ajout, fil, pages des autres, recommandations reçues et leur badge) et de ce que les autres voient de moi ; mes fiches de ce type sont **masquées, jamais supprimées** : remettre le type les fait revenir. Un lien direct vers une œuvre ou une fiche d'un type retiré s'ouvre toujours (décision 37). **Ordre des types** (issue #166) : dans les mêmes réglages, je range les types (poignée à glisser, « Monter » / « Descendre ») ; l'ordre est une donnée du compte, gardé hors ligne sur Android. Partout où des types sont listés pour moi (boutons de « Mes fiches », onglets du fil, des classements et des statistiques, choix du type à l'ajout, filtre de la page d'un utilisateur), ils suivent mon ordre, et le premier est le type choisi par défaut (ajout, classements, statistiques). Un type retiré garde sa place ; un type que l'app ne connaît pas est ignoré, un type connu absent de l'ordre vient à la fin. Par défaut, l'ordre du catalogue (décision 39) | S |

### 3.2 Types d'œuvres et caractéristiques

Toutes les œuvres partagent un tronc commun. Chaque type y ajoute ses caractéristiques propres.

**Tronc commun** : type, titre, titre original, année, langue originale, genres, synopsis court, visuel, source et identifiants externes, créateur de l'entrée et date de création.

| Caractéristique | Livre | Film | Série | Vidéo | Spectacle |
|---|---|---|---|---|---|
| Identifiants externes | ISBN-13, ISBN-10, id Open Library, id Google Books, ark BnF | id TMDB, id IMDb | id TMDB, id IMDb, id TVmaze | plateforme (YouTube, Vimeo, Dailymotion) et id de la vidéo, URL | uuid DATAtourisme |
| Genre | forme (facultative, issue #24) : roman, nouvelles, court roman, poésie, théâtre, conte, bande dessinée, manga, essai, biographie, mémoires, récit, journal ou correspondance, documentaire, guide pratique, autre ; distincte des `genres` du tronc commun (un polar : forme roman, genre policier) | | | | théâtre, concert, danse, opéra, comédie musicale, humour, cirque, marionnettes, autre |
| Personnes | auteurs, traducteur | réalisateurs, 5 acteurs principaux | créateurs, 5 acteurs principaux | chaîne | théâtre, opéra, comédie musicale : auteurs, metteurs en scène, acteurs principaux ; concert : artistes, premières parties ; tous : compagnie |
| Édition / production | éditeur, collection | pays de production | chaîne ou plateforme d'origine, pays | plateforme | représentations : lieu (obligatoire), salle, date et heures (facultatives) ; URL de la page du spectacle (organisateur, agenda, billetterie ; `http` ou `https`) |
| Dates | année de publication | année de sortie | année de début et année de fin | date de publication | dates des représentations |
| Taille | nombre de pages | durée (minutes) | nombre de saisons, nombre d'épisodes, durée moyenne d'un épisode | durée (secondes) | durée (minutes) |
| État | | | en cours / terminée / annulée (à la source) | indisponible depuis (supprimée ou privée, vérifiée chaque nuit) | représentation annulée |
| Visuel | couverture | affiche | affiche | miniature de la plateforme (lien) | affiche (téléversée, VIS-4) |
| Libellés dans l'app | « à lire », « lu », « lecteurs » | « à voir », « vu », « spectateurs » | « à voir », « vue », « spectateurs » | « à voir », « vue », « spectateurs » | « à voir », « vu », « spectateurs » |

- Les **mini-séries** sont des *séries* et les **téléfilms** des *films*, comme dans TMDB. Aucun traitement à part.
- Le dédoublonnage du catalogue (OEU-5) utilise l'identifiant le plus fiable de chaque type : ISBN-13 pour un livre, id TMDB pour un film ou une série, puis le titre normalisé + l'année + la première personne (auteur ou réalisateur). Une vidéo est unique par plateforme et id de vidéo.
- Ajouter un type plus tard revient à créer une nouvelle table de détails, un fournisseur de recherche et de visuel, et ses libellés. Les fiches, notes, classements et règles de partage ne changent pas.

Spectacles (décision 33, issue #74) :

- Seuls le **titre** et le **lieu** sont obligatoires : un spectacle a **au moins une représentation**, et toute représentation a un lieu. Tout le reste (genre, personnes, dates, heures, durée) est facultatif.
- Un spectacle est **une seule œuvre pour toutes ses représentations** : *Feu !* joué à Argentré-du-Plessis puis à Rennes est une œuvre avec deux représentations dans deux lieux. Les notes et les fiches portent donc sur le spectacle, pas sur une date.
- Une représentation a un **lieu** (obligatoire), une **salle** dans ce lieu (« Grand Théâtre », « le Club »), une **date**, une **heure de début** et une **heure de fin**, toutes facultatives (une heure exige une date), et peut être marquée **annulée**. Les heures sont locales au lieu (fuseau `Europe/Paris` par défaut).
- Un **lieu** est partagé entre les spectacles : nom (obligatoire), adresse, commune (code INSEE), coordonnées, site web. Il est dédoublonné par son uuid DATAtourisme, puis par la commune et le nom normalisé, avec confirmation de l'utilisateur.
- Les champs de personnes dépendent du **genre** : auteurs et metteurs en scène pour le théâtre, l'opéra et la comédie musicale ; premières parties pour un concert ; acteurs principaux, artistes et compagnie pour tous. Sans genre choisi, tous les champs sont permis. La liste des genres pourra s'allonger.
- Les noms (auteurs, metteurs en scène, acteurs, artistes, premières parties, compagnies) restent des libellés, comme pour les films. Ils alimentent la **saisie prédictive** (OEU-16).
- Le dédoublonnage (OEU-5) d'un spectacle repris de DATAtourisme se fait par son uuid DATAtourisme ; un spectacle saisi à la main, par le titre normalisé et le genre, avec confirmation de l'utilisateur.

### 3.3 Recherche et identification d'une œuvre

| ID | Fonction | Prio |
|---|---|---|
| OEU-1 | Choix du type (livre, film, série), puis recherche par titre (et auteur pour un livre), avec une liste de résultats et leurs visuels | M |
| OEU-2 | Livre : recherche par ISBN saisi à la main (ISBN-10 ou ISBN-13, clé de contrôle vérifiée) | M |
| OEU-3 | Livre : scan du code-barres EAN-13 avec la caméra (voir règles ci-dessous) | M |
| OEU-4 | Saisie manuelle d'une œuvre introuvable, avec les champs de son type | M |
| OEU-5 | Une œuvre déjà présente dans le catalogue partagé est réutilisée, sans doublon (§ 3.2) | M |
| OEU-6 | Film et série : les résultats affichent l'année et le réalisateur ou le créateur, pour distinguer les homonymes et les remakes | M |
| OEU-7 | Livre : scan en série (plusieurs livres à la suite sans quitter la caméra) | C |
| OEU-8 | Film : scan du code-barres d'un DVD ou Blu-ray | C |
| OEU-9 | Livre : « Acheter en librairie indépendante », un bouton par plateforme (Librairies indépendantes, Place des Libraires) qui ouvre la page du livre dans un onglet personnalisé du navigateur (Custom Tab, sinon le navigateur), jamais dans une WebView. URL construite à partir de l'ISBN-13, ou de l'ISBN-10 converti s'il est seul connu ; sans ISBN valide, rien n'est affiché ; jamais pour un film ou une série. Sur le détail de mes fiches (juste au-dessus de « Recommander »), la page de l'œuvre (sous l'ajout rapide) et la fiche partagée. Les plateformes sont une liste de données dans `:core` (nom, modèle d'URL avec `{isbn13}`) : en ajouter une est une ligne (décision 29, issue #42) | S |
| OEU-11 | Vidéo : ajoutée **par son lien** seulement (YouTube, Vimeo, Dailymotion ; formes courtes, *shorts*, lecteurs intégrés compris), jamais par titre ni à la main. Le serveur lit l'id dans le lien et interroge la plateforme : YouTube Data API si la clé `YOUTUBE_API_KEY` est configurée, sinon (ou quota épuisé) oEmbed, complété plus tard par la vérification de nuit ; oEmbed pour Vimeo ; API publique sans clé pour Dailymotion. Une plateforme non prise en charge donne `unsupported_platform` | M |
| OEU-12 | Vidéo : « Partager » depuis l'app YouTube, Vimeo ou Dailymotion (ou tout texte contenant un lien) ouvre vulubu sur la recherche du lien ; un seul résultat ouvre directement une nouvelle fiche *à voir*, ou ma fiche si la vidéo est déjà dans ma liste | M |
| OEU-13 | Vidéo : bouton « Regarder sur YouTube / Vimeo / Dailymotion » (page de l'œuvre, détail de ma fiche, fiche partagée), qui ouvre l'app de la plateforme ou le navigateur ; une vidéo indisponible le signale au-dessus | M |
| OEU-10 | Livre : éditeur et collection (200 caractères au plus chacun). Saisis à la main (OEU-4, facultatifs) ou repris des fournisseurs (éditeur : Open Library et Google Books ; collection : la série d'Open Library, `series_name`). Affichés avec leur libellé (« Éditeur : », « Collection : ») sur le détail de mes fiches, la page de l'œuvre et la fiche partagée. Un utilisateur qui a une fiche (non supprimée) sur le livre complète un champ **vide** (crayon sur le détail de sa fiche et sur la page de l'œuvre, écran 14, en ligne seulement) ; une valeur déjà renseignée ne se remplace pas : « Signaler une information erronée » (SOC-8), et un modérateur la corrige (API ou admin Django). Décision 30, issue #39. La **forme** d'un livre (issue #24) suit la même règle : choisie à la saisie manuelle, déduite prudemment des sujets d'Open Library et des catégories de Google Books (une seule forme claire, sinon rien ; « Fiction » seule donne roman), affichée « Forme : » et complétée sur l'écran 14 si elle manque | S |
| OEU-14 | Spectacle : recherche par **un bout du titre** (2 caractères au moins) **et une ville**, les deux obligatoires. Le serveur cherche dans le catalogue local (titre, et commune d'un lieu d'une représentation) puis dans **DATAtourisme** (fêtes et manifestations de type spectacle, titre et commune filtrés). Chaque résultat affiche le titre, le genre, le lieu et la commune, et les prochaines dates. Choisir un résultat DATAtourisme **pré-remplit** le formulaire du spectacle (OEU-15), que l'utilisateur relit et complète avant d'enregistrer (issues #77 et #79) | S |
| OEU-15 | Spectacle : formulaire de saisie, qu'il soit pré-rempli (OEU-14) ou vide (« introuvable ? saisir à la main », OEU-4). Titre et **une représentation avec son lieu** obligatoires ; genre, synopsis, durée, personnes du genre choisi, autres représentations (lieu, salle, date, heures) facultatifs. Le lieu se choisit parmi les lieux connus (OEU-17) ou se crée. Hors ligne, le spectacle, ses lieux et ses représentations sont créés localement et envoyés à la synchronisation (§ 6.3, issues #75, #78 et #79) | S |
| OEU-16 | Spectacle : **saisie prédictive** des noms, par rôle : à partir de 2 caractères, les noms déjà saisis dans le catalogue pour ce rôle (auteur, metteur en scène, acteur, artiste, première partie, compagnie), les plus ressemblants puis les plus cités d'abord (10 au plus). Un nom inconnu se saisit librement. Un nom injurieux ou fantaisiste est masqué par l'équipe depuis l'admin : il n'est plus jamais proposé. En ligne seulement ; hors ligne, le champ reste une saisie libre (issues #76 et #79) | S |
| OEU-17 | Spectacle : choix du **lieu** par son nom, avec saisie prédictive sur les lieux connus (nom, commune) ; sinon création d'un lieu (nom obligatoire ; adresse, commune, site web facultatifs). Un lieu repris de DATAtourisme apporte son adresse, sa commune et ses coordonnées, mais **pas de nom** (l'API n'en donne pas) : vulubu propose le lieu connu le plus proche dans la même commune (100 m au plus), sinon l'utilisateur saisit le nom, aidé du nom du contact de la fiche DATAtourisme quand il y en a un (issues #76 et #79) | S |
| OEU-18 | Spectacle : ajouter une représentation à un spectacle déjà catalogué (je l'ai vu dans un autre lieu ou à une autre date), depuis sa page ou ma fiche ; compléter un champ de personnes **vide**, par quelqu'un qui a une fiche sur ce spectacle (comme OEU-10). En ligne seulement. Remplacer une valeur reste aux modérateurs, sur signalement (SOC-8, motif `wrong_info`) (issues #75 et #80) | S |
| OEU-19 | Spectacle : reprendre l'image d'une fiche DATAtourisme comme affiche, avec ses crédits et dans le respect de sa date de fin de droits | C |

Règles de la recherche DATAtourisme (OEU-14) :

1. Le serveur appelle `GET /v1/entertainmentAndEvent` avec la clé `DATATOURISME_API_KEY` (en-tête `X-API-Key`), jamais l'app. Sans clé configurée, seule la recherche locale répond.
2. Filtres : `label[text]` sur le bout du titre, `isLocatedAt.address.addressLocality[text]` sur la ville, et les classes de spectacle de l'ontologie (`type[in]=ShowEvent,TheaterEvent,Concert` : une pièce est souvent typée `TheaterEvent` sans `ShowEvent`). Champs demandés : libellé, types, thèmes, descriptions, représentations (`takesPlaceAt`), adresse et coordonnées, contact, producteur.
3. Correspondance : titre ← `label` ; synopsis ← `shortDescription`, sinon `description` (2 000 caractères au plus), dans la langue de l'utilisateur sinon en français ; genre ← type (`TheaterEvent` → théâtre, `Concert` → concert), sinon thème (`Theatre`), sinon vide ; une représentation par entrée de `takesPlaceAt` (date de début, heures de début et de fin), 50 au plus, les plus proches d'aujourd'hui d'abord ; lieu ← adresse, code INSEE et coordonnées (OEU-17) ; URL de la page du spectacle ← premier `hasContact.homepage` en `http` ou `https`. DATAtourisme ne donne **ni auteur, ni metteur en scène, ni acteurs, ni première partie** : ils sont saisis par l'utilisateur, avec la saisie prédictive.
4. Les réponses sont gardées **24 heures** dans le cache des fournisseurs (un agenda change vite), contre 30 jours pour les autres fournisseurs. Pour tous les fournisseurs, une réponse **sans résultat** (404, liste vide) n'est gardée que 24 heures : un livre introuvable est recherché de nouveau le lendemain (issue #88).
5. Le quota de la clé est de 1 000 requêtes par heure pour tout le serveur. Une erreur 429 ou 5xx de DATAtourisme n'est pas relancée pendant la requête de l'utilisateur : la recherche locale répond seule, avec un message « DATAtourisme indisponible, réessayez plus tard ». Après une erreur 429, plus aucun appel n'est fait jusqu'à la fin de la pause demandée (`Retry-After`, 1 heure par défaut), pour tous les processus du serveur.
6. Le producteur de la fiche (`hasBeenCreatedBy`, office de tourisme) est gardé avec le spectacle, pour l'attribution (§ 7).

Règles du catalogue de la BnF (issue #88) :

1. Le serveur interroge l'API SRU du catalogue général (`catalogue.bnf.fr/api/SRU`, sans clé, URL configurable), notices au format UNIMARC, documents imprimés seulement (`bib.doctype any "a"`, monographies).
2. Place dans la chaîne des livres : après Open Library, avant Google Books, pour l'ISBN comme pour le titre et l'auteur. La recherche s'arrête au premier fournisseur qui trouve : la BnF répond surtout pour les livres français qu'Open Library connaît mal (éditions récentes, ISBN `979-10`).
3. Par ISBN : `bib.isbn any "<ISBN-13> <ISBN-10>"` (les livres anciens ne sont catalogués qu'avec leur ISBN-10). Par titre : `bib.title all "…"`, et `bib.author all "…"` si l'auteur est donné.
4. Correspondance : titre ← 200 $a (et $e, le sous-titre) ; auteurs ← 700 et 701 (rôle auteur ou sans rôle ; sinon 702 sans rôle) ; traducteurs ← rôle 730 ; éditeur ← 214 $c, sinon 210 $c ; collection ← 225 $a ; année ← 100 ; pages ← 215 ; ISBN ← 010 ; forme (issue #24) ← 105, position 11 (roman, théâtre, essai, correspondance, nouvelles, poésie) ; l'ark de la notice est gardé (`bnf_id`).
5. Pas de couverture à la BnF : elle vient d'Open Library ou de Google Books par l'ISBN.
6. Données sous Licence Ouverte (Etalab) : « Source : BnF » en bas de la page d'un livre repris de la BnF et dans « À propos » (§ 7).

Règles du scan (OEU-3) :

1. Le décodage se fait sur l'appareil, sans réseau.
2. v1 : **Google Code Scanner** (ML Kit via Google Play services, `GmsBarcodeScanning`). L'écran de scan est fourni par Play services, donc l'app n'a **pas besoin de la permission CAMERA**. Le scan est limité au format `FORMAT_EAN_13`.
3. Le code est accepté s'il commence par **978 ou 979** et si sa clé de contrôle est valide. Il est alors utilisé comme ISBN-13 pour `works/lookup/?type=book&isbn=`. Sinon : message « ce n'est pas un code de livre », puis retour à la recherche.
4. Le code complémentaire à 5 chiffres (prix), parfois imprimé à côté de l'EAN, est ignoré.
5. Un ISBN valide mais introuvable mène à la saisie manuelle (OEU-4), avec l'ISBN déjà rempli.
6. Si Google Play services est absent, ou si le module de scan est indisponible ou refuse de s'installer, le bouton de scan est masqué et la saisie de l'ISBN reste possible.
7. Évolution prévue : CameraX + ML Kit Barcode Scanning (modèle intégré à l'APK, avec la permission CAMERA). Elle donne un aperçu intégré à l'app, le scan en série (OEU-7) et la prise en charge des appareils sans Google Play services.

### 3.4 Visuels (couvertures et affiches)

| ID | Fonction | Prio |
|---|---|---|
| VIS-1 | Récupération automatique du visuel par le serveur, auprès du fournisseur du type (tableau ci-dessous) | M |
| VIS-2 | Le visuel est stocké sur le serveur (une seule fois par œuvre) et en cache local sur l'appareil, pour la consultation hors ligne | M |
| VIS-3 | Sans visuel trouvé : un visuel généré (titre, auteur ou réalisateur, sur un fond dont la couleur dépend du type), jamais une image cassée | M |
| VIS-4 | L'utilisateur peut photographier ou choisir une image pour une œuvre qui n'a pas de visuel | S |
| VIS-5 | Signaler un mauvais visuel (modération dans l'admin) | C |
| VIS-6 | Vidéo : la miniature est un **lien** vers l'image de la plateforme, ni téléchargée ni stockée ; l'app la charge directement (la plateforme voit alors l'adresse IP de l'appareil, ce que dit la politique de confidentialité) | M |

Fournisseurs par type :

| Type | Recherche et métadonnées | Visuel | Repli |
|---|---|---|---|
| Livre | Open Library (`search.json`), puis le catalogue de la **BnF** (API SRU, issue #88), puis Google Books | Livre venu de la BnF : sa couverture au catalogue de la BnF, `catalogue.bnf.fr/couverture?appName=NE&idArk={ark}&couverture=1` (issue #174 ; une page HTML en erreur 500 = pas de couverture). Puis `covers.openlibrary.org/b/isbn/{isbn}-L.jpg?default=false` (404 = pas de couverture) ; sans ISBN : `cover_i` de la recherche Open Library | Google Books, champ `imageLinks` (la plus grande taille) ; en dernier, la couverture de la BnF du livre trouvé par son ISBN (API SRU) |
| Film | **TMDB** (`search/movie`, `movie/{id}` avec `append_to_response=credits,external_ids`), langue `fr-FR` puis titre original | `poster_path` de TMDB, servi par `image.tmdb.org` (taille `w780`) ; l'affiche en français est préférée, sinon l'affiche originale | **OMDb**, recherche par id IMDb, champ `Poster` |
| Série | **TMDB** (`search/tv`, `tv/{id}` avec `credits,external_ids`) | `poster_path` de TMDB (taille `w780`) | **TVmaze** (`search/shows`, `shows/{id}`), champ `image.original` |
| Spectacle | **DATAtourisme** (`entertainmentAndEvent`, OEU-14) et catalogue local | aucun en v1 : visuel généré (VIS-3) ou téléversé (VIS-4) ; l'image de DATAtourisme viendra plus tard (OEU-19) | |

Règles de récupération (côté serveur, tâche procrastinate, queue `artwork`) :

1. Le fournisseur principal du type est essayé, puis le repli.
2. Une image de moins de 1×1 px ou de moins de 1 Ko est rejetée (pixel de remplacement).
3. L'image est normalisée en JPEG/WebP, avec une largeur maximale de 600 px, plus une vignette de 200 px. Les couvertures et les affiches gardent leur rapport largeur/hauteur. L'interface les affiche dans un cadre 2:3.
4. Les erreurs 429 et 5xx entraînent une remise en file avec un délai (`Retry-After` s'il est fourni), comme dans le planner de batosurlo. Les autres erreurs : 3 essais au maximum.
5. User-Agent identifiant l'application. Les clés (`GOOGLE_BOOKS_API_KEY`, `TMDB_API_TOKEN`, `OMDB_API_KEY`) restent dans les settings et ne sont jamais commitées. Un fournisseur sans clé configurée est simplement sauté.
6. Les URL de base des fournisseurs (dont `TMDB_IMAGE_BASE_URL`) sont des valeurs de configuration.
7. Sans visuel (`none` ou `error`), l'œuvre est réessayée plus tard (issue #174) : 1 jour, 7 jours puis 30 jours après, à une heure tirée au hasard dans la journée pour ne jamais grouper les appels ; puis plus jamais. Un visuel trouvé ou téléversé n'est jamais repris. La commande `retry_artwork` refait un essai pour toutes les œuvres sans visuel, étalé sur quelques heures, après l'ajout d'un fournisseur.

### 3.5 Fiche

Une fiche fonctionne de la même façon pour les trois types. Seuls quelques champs dépendent du type.

| ID | Fonction | Prio |
|---|---|---|
| FIC-1 | Créer une fiche à partir d'une œuvre : seule l'œuvre est demandée ; statut (*à lire / à voir* par défaut), date de fin (vide par défaut), note objective, note personnelle, avis et note partagée sont facultatifs | M |
| FIC-2 | Modifier et supprimer sa fiche | M |
| FIC-3 | Statut : *à lire / à voir* (par défaut), *en cours*, *fini*, *abandonné* ; affiché « à lire / à voir » et « lu / vu / vue » selon le type | S |
| FIC-4 | Relecture ou revisionnage : plusieurs fiches possibles pour la même œuvre et le même utilisateur | S |
| FIC-5 | Visibilité par fiche : *privée*, *amis*, *publique* (décision 34) | M |
| FIC-6 | Fonctionne hors ligne, avec synchronisation dès que le réseau revient | M |
| FIC-7 | Série : une seule fiche par série (par visionnage), avec le champ « saisons vues » pour indiquer la partie regardée | M |
| FIC-8 | Prêt d'un livre : depuis le détail d'une de mes fiches de livre, « Prêter » ouvre la liste de mes **amis** (SOC-11) pour choisir l'emprunteur ; le prêt est daté du jour. Tant qu'il court, la fiche affiche « Prêté à &lt;pseudo&gt; depuis le &lt;date&gt; » et un bouton « Je l'ai récupéré », qui termine le prêt ; les prêts passés restent listés sous le prêt en cours. L'onglet « Prêts » de l'écran « Livres prêtés et empruntés » de mon profil (écran 18) montre les prêts en cours, puis les prêts rendus. L'emprunteur voit aussi le prêt, en lecture seule : « Prêté par &lt;pseudo&gt; depuis le &lt;date&gt; » sur sa fiche du livre s'il en a une, et l'onglet « Emprunts » du même écran (écran 18), qui propose d'ajouter le livre « à lire » s'il n'en a pas de fiche (issue #170). Personne d'autre ne voit un prêt. La liste des amis demande le réseau ; le prêt et le retour s'enregistrent ensuite hors ligne comme toute modification de fiche (FIC-6). Un prêt reste si nous ne sommes plus amis (décision 38, issue #160) | S |

Champs communs :

| Champ | Type | Obligatoire | Remarque |
|---|---|---|---|
| œuvre | référence | oui | son type détermine les champs spécifiques |
| date de fin | date | non | **vide par défaut**, jamais pré-remplie ; pas dans le futur ; « fini le » ou date du dernier épisode vu ; toujours vide quand le statut est *à lire / à voir* |
| note objective | entier de 0 à 5 | non | vide = *non notée* ; la qualité de l'œuvre selon l'utilisateur, indépendamment de son goût |
| note personnelle | entier de 0 à 5 | non | vide = *non notée* ; ce que l'utilisateur a ressenti : plaisir, coup de cœur |
| avis | texte, 5000 caractères au maximum | non | **visible de l'auteur seul**, jamais montré aux autres ni agrégé, quelle que soit la visibilité de la fiche |
| note partagée | texte, 5000 caractères au maximum | non | visible de ceux qui peuvent voir la fiche : rien pour une fiche *privée*, les amis pour *amis*, tout utilisateur connecté pour *publique* |
| citation ou réplique préférée | texte, 500 caractères au maximum | non | |
| tags | liste de libellés libres | non | ex. « polar », « vacances », « au ciné avec Léa » |
| statut | à lire (livre) ou à voir (film, série) / en cours / fini / abandonné | oui | défaut *à lire / à voir* |
| visibilité | privée / amis / publique | oui | défaut repris du profil, lui-même **privée** par défaut |

Champs spécifiques :

| Type | Champ | Valeurs | Obligatoire |
|---|---|---|---|
| Livre | format | papier / numérique / audio | non |
| Film | support | cinéma / télévision / streaming / DVD ou Blu-ray | non |
| Film | version | VO / VF / VOST | non |
| Série | saisons vues | liste de numéros de saison (ex. 1, 2, 3), bornée par le nombre de saisons connu | non (vide = toute la série) |
| Série | support | télévision / streaming / DVD ou Blu-ray | non |
| Série | version | VO / VF / VOST | non |
| Spectacle | représentation | une des représentations du spectacle : celle où je suis allé, ou où je compte aller | non |

- Spectacle : choisir une représentation datée et passée propose sa date comme date de fin, sans l'imposer. Une représentation supprimée du catalogue laisse la fiche intacte, sans représentation.

Règles des notes :

- Deux notes indépendantes, **entières de 0 à 5**, toutes les deux **facultatives** : une fiche peut n'avoir aucune note, une seule, ou les deux. Une œuvre peut recevoir 5 en objectif et 2 en personnel (« un chef-d'œuvre, mais pas pour moi »), ou l'inverse.
- *Non notée* et 0 sont deux choses différentes : 0 est une note (la plus basse), *non notée* est l'absence de note.
- Affichage : deux rangées de 5 symboles pleins ou vides, avec des libellés distincts et une icône différente (une étoile pour l'objective, un cœur pour la personnelle). 0 = aucun symbole plein. Une note absente est affichée « non notée » (symboles grisés en saisie, rangée masquée en lecture).
- Saisie : une nouvelle fiche part *non notée*. Toucher un symbole donne la note, toucher le premier symbole déjà sélectionné revient à 0, et un bouton « effacer » à côté de la rangée revient à *non notée*. Un texte d'aide d'une ligne sous chaque rangée explique la différence entre les deux notes.
- Les moyennes (personnelles et communautaires), les écarts et les classements par note ne comptent que les fiches qui ont la note concernée ; une fiche non notée n'est jamais comptée comme un 0.
- Les mêmes règles s'appliquent aux trois types.

### 3.6 Classement et consultation

| ID | Fonction | Prio |
|---|---|---|
| CLA-1 | « Mes fiches » : liste des dernières fiches, la plus récente en premier (par date de fin, ou par date de création pour une fiche sans date de fin), avec **un bouton à deux états par type** (enfoncé : plein ; relâché : contour ; état `selected` exposé à l'accessibilité), sans bouton « Tout » : tous enfoncés font « Tout ». Toucher un bouton l'enfonce ou le relâche, jamais le dernier enfoncé ; un appui long n'enfonce que lui, ou tous de nouveau s'il était seul (action d'accessibilité). Tous enfoncés la première fois, puis la dernière combinaison est gardée **sur l'appareil** (pas sur le serveur) d'un lancement à l'autre. Un seul type enfoncé : « + » le présélectionne et les statuts disent « Lus », « Vus »… ; plusieurs : « + » ouvre le choix du type et les statuts sont neutres (« Finis »…). Une seule ligne, défilante sur un écran étroit (décision 36, issue #96). Filtre rapide par statut (tout / à lire ou à voir / en cours / finis) | M |
| CLA-2 | Tri par date, note objective, note personnelle, titre, ou auteur / réalisateur ; filtres par type, année, tag, statut, note objective ou personnelle minimale, forme d'un livre (parmi celles de mes livres, dès que *Livres* est enfoncé, issue #24). Tri et filtres s'appliquent aux types enfoncés ; « Effacer les filtres » ne touche pas aux boutons de type (issue #96) | M |
| CLA-3 | « Mon classement » : un top personnel **par type**, ordonné par note personnelle (ou objective, au choix), l'utilisateur départageant les égalités par glisser-déposer | S |
| CLA-4 | Statistiques personnelles par type : œuvres finies par mois et par année (fiches *fini* avec une date de fin), moyennes des deux notes, écart moyen entre note objective et note personnelle, auteurs ou réalisateurs les plus fréquents, pages lues et heures de films et de séries vues | S |
| CLA-5 | Recherche plein texte dans ses propres fiches | C |

### 3.7 Partage et social

| ID | Fonction | Prio |
|---|---|---|
| SOC-1 | Suivre et ne plus suivre un utilisateur (modèle asymétrique « abonnements »), **sans confirmation** : ses fiches *publiques* arrivent dans mon fil (décision 34) | M |
| SOC-2 | Fil : les dernières fiches visibles des comptes suivis, tous types confondus, avec un filtre par type | M |
| SOC-3 | Page d'une œuvre : visuel, caractéristiques du type, moyennes communautaires de la note objective et de la note personnelle (une décimale), nombre de lecteurs ou de spectateurs (fiches *fini*), notes partagées visibles ; ajout en un geste à ma liste (SOC-9) | M |
| SOC-4 | Page d'un utilisateur : profil et fiches visibles, filtrables par type | M |
| SOC-5 | Classements communautaires **par type** : œuvres les mieux notées (en note objective ou en note personnelle) et les plus lues ou vues sur une période (fiches *fini* dont la date de fin tombe dans la période). Une œuvre n'y figure qu'avec au moins N fiches partagées (*amis* ou *publique*). N est réglé par `RANKINGS_MIN_ENTRIES` : **2 au lancement**, à relever quand le volume le permettra | S |
| SOC-6 | *Retiré en v0.33 : remplacé par SOC-11 (décision 34)* | — |
| SOC-7 | J'aime et commentaires sur une fiche | C |
| SOC-8 | Bloquer un utilisateur ; signaler un utilisateur (depuis sa page), une fiche (sa note partagée, depuis l'écran de la fiche, jamais depuis les listes : décision 25), une recommandation reçue (son message, depuis la boîte de réception : SOC-10) ou une information erronée d'une œuvre (éditeur ou collection d'un livre, depuis la page de l'œuvre ou l'écran 14 : OEU-10) | S |
| SOC-9 | Ajouter à ma liste une œuvre vue chez les autres, en un geste : deux boutons dans l'en-tête de la page de l'œuvre, un **bouton divisé** sur chaque fiche du fil et des pages utilisateur : sa partie principale, « + à lire / à voir », ajoute en un geste ; sa flèche « ▾ » ouvre un menu avec *lu / vu* (décision 26). *À lire / à voir* crée une fiche au statut *à lire / à voir*, *lu / vu* une fiche au statut *fini* **sans date de fin** (décision 16). La fiche est créée tout de suite, sans formulaire, avec la visibilité par défaut, hors ligne comme toute fiche (FIC-6) ; un message la confirme et propose « Modifier », qui ouvre le formulaire de la fiche. Si j'ai déjà une fiche pour l'œuvre, les boutons laissent place à « Dans votre liste : &lt;statut&gt; » (statut de ma fiche la plus récente), qui ouvre ma fiche. L'app le sait par ses propres fiches (base locale), sans champ ajouté à l'API (décision 24) | S |
| SOC-10 | Recommander une œuvre à un ou plusieurs **amis** (SOC-11 ; jamais en cas de blocage), depuis la page de l'œuvre ou depuis le détail d'une de mes fiches : l'icône « Recommander » ouvre l'écran 12, liste des amis à cocher (ceux qui ont déjà une recommandation de cette œuvre en attente de ma part sont grisés, « Déjà recommandé ») et message facultatif de 280 caractères au plus. Le destinataire la trouve dans sa **boîte de réception** (écran 13), ouverte par une icône dans la barre du fil ; un badge sur l'onglet *Fil* et sur cette icône compte les recommandations en attente (pas de notification push). Sur chacune : « Refuser », ou « Accepter », qui ouvre le formulaire d'une nouvelle fiche *à lire / à voir* sur l'œuvre ; la recommandation est acceptée quand une fiche du destinataire pour cette œuvre arrive au serveur, **quel que soit le chemin** (formulaire, ajout rapide, recherche), hors ligne compris. Si l'œuvre est déjà dans sa liste, « Dans votre liste : &lt;statut&gt; » remplace « Accepter » et « OK » l'accepte sans seconde fiche. Un menu sur chaque recommandation permet de la signaler ou de bloquer l'expéditeur. L'expéditeur ne connaît jamais la réponse. Une seule recommandation en attente par (expéditeur, destinataire, œuvre) ; au plus `RECOMMENDATIONS_DAILY_LIMIT` destinataires par expéditeur sur 24 heures glissantes (**20**) ; les recommandations répondues sont gardées (décision 28) | S |
| SOC-11 | **Amis** : demander à un utilisateur d'être son ami, depuis sa page (« Ajouter comme ami ») ; il **accepte** ou **refuse** (écran 16, ouvert depuis mon profil, avec un badge sur l'onglet *Profil* : pas de notification push). Si l'autre m'a déjà demandé, ma demande accepte la sienne. Accepter rend amis **et** abonné l'un à l'autre (chacun peut ensuite ne plus suivre sans rompre l'amitié). Les amis voient les fiches *amis* l'un de l'autre et peuvent se recommander des œuvres (SOC-10). Je peux annuler une demande en attente (« Demande envoyée ») : cette annulation ne retire jamais une amitié acceptée entre-temps ; l'un ou l'autre peut retirer l'amitié, sans que l'autre en soit averti, les abonnements restent. Un **refus est silencieux** : la demande disparaît, l'expéditeur retrouve « Ajouter comme ami » et ne peut redemander qu'après `FRIEND_REQUEST_RETRY_DAYS` (**30** jours). Jamais en cas de blocage : bloquer met fin à l'amitié et aux demandes dans les deux sens (décision 34) | M |
| SOC-12 | **Partager** une œuvre **hors de vulubu** (messagerie, réseau social, SMS, e-mail), depuis le détail d'une de mes fiches, quel que soit son statut : un message prêt à envoyer, dans la langue de l'app, sans statut ni verbe — livre : « « <titre> » de <auteur> (<éditeur>, <année>) », film : « « <titre> » de <réalisateur> (<année>) », série, vidéo, spectacle : « « <titre> » » ; un champ absent part avec sa ponctuation — suivi d'un **lien public** `SITE_URL/s/<jeton>/` (8 caractères aléatoires), lisible **sans compte** pendant **30 jours** (`SHARE_LINK_DAYS`) : visuel, titre, auteurs ou réalisateurs, éditeur, année, ma note personnelle en étoiles, « Partagé par <pseudo> », ma note partagée, liens vers les librairies indépendantes pour un livre (OEU-9) et vers l'app et la webapp. Un nouveau lien à chaque partage, **instantané** de la note partagée et de la note personnelle ; jamais l'avis ni les tags. Android : la feuille de partage du système (`ACTION_SEND` dans `Intent.createChooser`), sans SDK tiers ni raccourci par réseau ; sans réseau ou avant la synchronisation de la fiche, le message part sans lien. Webapp : `navigator.share()`, sinon « Copier le message » et un bouton par réseau qui a une URL de partage, le texte encodé dans l'URL (WhatsApp : `https://wa.me/?text=…`, issue #127). L'aperçu de la page publique dans les messageries (`og:image`, avec sa taille) est la vignette du visuel (200 px de large), plus légère, quand ses deux côtés atteignent 200 px (minimum de Facebook) ; sinon, pour une image en largeur, le visuel entier (décision 35, issue #126) | S |
| SOC-13 | **Visionnages** (issue #139) : dire sur quelle plateforme de streaming j'ai regardé un film ou une série (Netflix, Prime Video, Disney+, Apple TV+, Canal+, Max, Paramount+, arte.tv, france.tv, MUBI, Autre), depuis la page de l'œuvre (« J'ai regardé sur… ») ou depuis le formulaire de la fiche, où un champ plateforme apparaît sous le support quand il est *streaming* (un autre support le masque et l'efface ; il est vide à chaque ouverture et chaque enregistrement avec une plateforme ajoute un visionnage). Un visionnage ne dépend pas d'une fiche, et on peut en ajouter plusieurs. La page de l'œuvre montre le **dernier visionnage** de chacun (« Ana · Netflix · 12 déc. ») : le mien, que je peux supprimer, puis ceux de mes amis, puis les autres. Le détail de ma fiche et la fiche partagée montrent le dernier visionnage de l'auteur à côté du support (« Streaming · Netflix »). Qui voit mes visionnages suit ma **visibilité par défaut**, lue à chaque affichage. Ce n'est pas le « où regarder » (hors périmètre) : ni disponibilité, ni lien vers la plateforme. Hors ligne sur Android : le visionnage part à la synchronisation | S |

Règles de visibilité, appliquées **par le serveur** et jamais seulement par l'application :

- *privée* : visible seulement par l'auteur.
- *amis* : visible par l'auteur et par ses amis (SOC-11). Suivre quelqu'un ne suffit pas : on ne voit alors que ses fiches *publiques* (décision 34).
- *publique* : visible par tout utilisateur connecté.
- L'**avis** et les **tags** d'une fiche ne sont jamais montrés à un autre utilisateur, quelle que soit sa visibilité. Les autres voient la **note partagée**, les notes, le statut, la date et la citation.
- Un blocage, dans un sens ou dans l'autre, cache les fiches et le profil de chacun à l'autre, et empêche de s'abonner ou de devenir amis (SOC-8).
- Les moyennes communautaires ne comptent que les fiches *publiques* et *amis*. Les fiches privées ne sont jamais agrégées.
- Une nouvelle fiche est **privée par défaut**. Pour que le partage vive malgré tout, l'écran d'édition affiche la visibilité bien en vue, avec un sélecteur en un geste. Au premier lancement, l'app propose aussi de changer la visibilité par défaut dans le profil, sans rien imposer.
- Les classements ne mélangent jamais les types : un livre n'est pas comparé à un film.

### 3.8 Bibliographies (issue #59)

Une **bibliographie** est une liste d'œuvres choisie et ordonnée par ses auteurs : « Les grands space operas », « Pour découvrir le cinéma coréen ». Elle mélange tous les types (livres, films, séries, vidéos) et n'exige pas d'avoir une fiche pour chaque œuvre.

| ID | Fonction | Prio |
|---|---|---|
| BIB-1 | Onglet **Bibliographies** dans la barre du bas, à la place de *Classements* : liste de mes bibliographies (celles dont je suis auteur), la plus récemment modifiée en premier. Les écrans de classement (CLA-3, SOC-5) restent dans le code mais ne sont plus accessibles ; leur sort sera décidé plus tard | S |
| BIB-2 | Créer une bibliographie : un **titre** (200 caractères au plus), une **note publique** et une **note privée** (5 000 caractères au plus chacune), des **tags** (20 au plus, 50 caractères chacun) et une **visibilité** *privée* (défaut) ou *publique*. Un utilisateur est auteur de **100 bibliographies au plus** (`BIBLIOGRAPHIES_PER_USER_LIMIT`). Tout auteur la modifie ; seul son **créateur** la supprime, ou n'importe quel auteur une fois le créateur parti | S |
| BIB-3 | Y ajouter des œuvres du catalogue, **50 au plus**, chacune une seule fois, avec un **commentaire** facultatif (1 000 caractères au plus) ; les retirer, les réordonner ; ajouter une œuvre depuis sa page (« Ajouter à une bibliographie ») | S |
| BIB-4 | **Co-auteurs** : d'autres utilisateurs peuvent être ajoutés comme auteurs ; tous les auteurs modifient la bibliographie. Une bibliographie disparaît avec son dernier auteur | S |
| BIB-5 | **Recherche** en haut de la liste : dans mes bibliographies (titre, tags, notes) et dans les bibliographies publiques des autres (titre, note publique) | S |
| BIB-6 | Bibliographies publiques d'un utilisateur sur sa page (SOC-4) | C |

Règles :

- La **note privée** et les **tags** appartiennent à la bibliographie : ses auteurs les voient et les modifient, un lecteur ne les voit jamais. Ces tags sont **distincts** des tags des fiches.
- *Privée* : visible de ses seuls auteurs. *Publique* : visible de tout utilisateur connecté, sauf en cas de blocage avec l'un de ses auteurs (SOC-8), et tant qu'un de ses auteurs a un compte actif. Il n'y a pas de niveau *abonnés*. Une bibliographie que je ne peux pas voir n'existe pas pour moi (404).
- Les œuvres d'une bibliographie ne sont modifiées que par ses auteurs. Chaque modification met à jour sa date de modification et renvoie la bibliographie entière. Les écritures sur une même bibliographie passent l'une après l'autre (verrou sur sa ligne) : deux ajouts simultanés n'obtiennent jamais la même position.
- Comme ailleurs (issue #17), une app qui ne connaît pas un type d'œuvre ne reçoit pas les œuvres de ce type : elles sont omises de la bibliographie et de son nombre d'œuvres.
- En ligne seulement en v1 : pas de copie locale ni de synchronisation (§ 6.3).
- Modèle de données : [data-model.md](data-model.md) § 12. Les règles des co-auteurs (qui ajoute, qui retire, invitation) seront précisées par l'issue #63.

## 4. Modèle de données (serveur)

Le modèle de données détaillé (tables PostgreSQL, colonnes, contraintes, index, cycle de vie, modèle local Room) est dans un document à part : **[data-model.md](data-model.md)**.

En résumé :

- `catalog_work` porte le tronc commun des œuvres. Il y a une table de détails par type (`catalog_book_details`, `catalog_film_details`, `catalog_series_details`), dont la cohérence avec le type de l'œuvre est garantie par une clé étrangère composite `(work_id, work_type)`.
- Un spectacle a sa table de détails (`catalog_show_details`), ses représentations (`catalog_show_performance`), chacune dans un lieu partagé (`catalog_venue`). Les noms de personnes des spectacles sont recopiés dans un dictionnaire par rôle (`catalog_name_suggestion`) pour la saisie prédictive.
- `catalog_artwork` porte le visuel d'une œuvre, `catalog_lookup_cache` le cache des fournisseurs (30 jours, 24 heures pour DATAtourisme et pour toute réponse sans résultat).
- `entries_entry` porte les fiches : identifiant UUID généré par l'app, deux notes `smallint` de 0 à 5 facultatives (`NULL` = non notée), date de fin facultative, champs spécifiques au type contrôlés par des contraintes `CHECK`, suppression logique (`deleted_at`) et `updated_at` comme curseur de synchronisation.
- `accounts_user` est un modèle utilisateur Django personnalisé (connexion par e-mail), `accounts_profile` porte le pseudo et la visibilité par défaut. Les tables `social_*` portent les abonnements, les blocages et les signalements.
- Les tables `bibliographies_*` portent les bibliographies, leurs auteurs, leurs œuvres ordonnées et leurs tags (§ 3.8).

## 5. API REST

Préfixe `/api/v1/`, JSON, authentification `Authorization: Bearer <access>` (djangorestframework-simplejwt). Le contrat détaillé (OpenAPI générée par drf-spectacular) se trouvera dans `docs/api.md`.

Une œuvre est renvoyée avec ses champs communs et un objet `details` dont le contenu dépend de `type`. Un spectacle porte en plus `performances`, triées par date (les représentations sans date en dernier), chacune avec son lieu (`venue`). Un spectacle repris de DATAtourisme porte `attribution` (`source`, `license`, `producer`), à afficher sur sa page (§ 7) ; `null` pour les autres œuvres. Une fiche est renvoyée avec ses champs communs et les champs spécifiques de son type.

| Méthode | Route | Rôle |
|---|---|---|
| POST | `auth/register/`, `auth/token/`, `auth/token/refresh/`, `auth/logout/`, `auth/password/reset/`, `auth/verify-email/resend/` | compte ; la connexion est refusée tant que l'e-mail n'est pas vérifié (`email_not_verified`) |
| POST | `auth/google/` | CPT-5 : `{"id_token", "pseudo"?, "language"}` → `{"access", "refresh", "created"}` ; un compte inconnu sans pseudo donne `pseudo_required` ; 404 si `GOOGLE_OAUTH_CLIENT_ID` n'est pas configuré |
| (en-têtes) | `auth/token/`, `auth/google/` | l'app publiée ajoute `X-Vulubu-Version` (ex. `0.7.10`) et `X-Android-Sdk` (ex. `34`) ; une connexion réussie enregistre une ligne anonyme (jour, versions) dans `stats_login_version`. Facultatifs : absents, la connexion n'est pas comptée ; mal formés, la valeur est inconnue ; jamais un refus (ADM-7, décision 27) |
| PUT/DELETE | `me/avatar/` | avatar (image ré-encodée en WebP carré de 256 px) |
| GET/PATCH/DELETE | `me/` | mon profil (`has_password` est faux pour un compte créé avec Google ; `work_types`, CPT-7 : `null` tant que je n'ai pas choisi, sinon au moins un type, rendus dans l'ordre du catalogue ; `work_types_order`, issue #166 : `null` pour l'ordre du catalogue, sinon tous les types, chacun une fois, ceux qu'on n'envoie pas ajoutés à la fin ; un type inconnu est refusé) ; `DELETE` supprime le compte, avec `{"password"}` redemandé, ou `{"pseudo"}` pour un compte sans mot de passe (CPT-6) |
| GET | `me/export/` | export RGPD : fichier JSON (profil, fiches même privées, étiquettes, bibliographies dont je suis auteur avec leur note privée, leurs tags et leurs œuvres, abonnements, abonnés, amis, demandes d'ami en attente, livres prêtés et empruntés) |
| GET | `me/following/`, `me/followers/` | mes abonnements, mes abonnés |
| GET | `me/borrowed/` | les livres que mes amis m'ont prêtés, en cours d'abord puis rendus, du plus récent au plus ancien : `id`, `lender` (`pseudo`, `avatar_url`, `null` pour un compte supprimé), `work`, `entry_id` (ma fiche du livre, `null` sans fiche), `lent_on`, `returned_on` ; sans le prêt d'une fiche que le prêteur a supprimée (FIC-8, issue #170) |
| GET | `me/friends/?work=` | mes amis actifs, sans blocage (SOC-11, SOC-10) ; avec `work`, `already_recommended` marque ceux qui ont déjà cette œuvre en attente de ma part (404 si l'œuvre est inconnue) |
| GET/POST | `recommendations/` | mes recommandations reçues en attente, des plus récentes aux plus anciennes (200 au plus ; ni expéditeur inactif ni blocage) / recommander `{"work_id", "recipients": [pseudos], "message"?}` → 201 `{"sent"}`. Un destinataire qui a déjà l'œuvre en attente de ma part est ignoré mais compté ; un pseudo qui n'est pas un ami refuse tout l'envoi (`not_mutual`), tout comme le dépassement du plafond quotidien (`daily_limit`) (SOC-10) |
| GET | `recommendations/count/` | `{"pending"}`, le badge |
| POST | `recommendations/{id}/accept/`, `recommendations/{id}/decline/` | accepter (l'œuvre est déjà dans ma liste) / refuser une de mes recommandations en attente (204 ; 404 sinon). Enregistrer une fiche sur l'œuvre (`PUT entries/{uuid}/`) accepte aussi ses recommandations en attente |
| GET | `works/lookup/?type=book\|film\|series\|video\|show&q=` (ou `&isbn=` pour un livre, `&url=` pour une vidéo, obligatoire ; `&city=` obligatoire pour un spectacle) | recherche dans le catalogue local, puis chez les fournisseurs du type (avec cache) ; une vidéo déjà cataloguée est rendue sans appel à sa plateforme (OEU-11). Spectacle : `q` de 2 caractères au moins et `city` (`city_required` sinon) ; chaque résultat porte `synopsis`, son genre et `datatourisme_uuid` dans `details`, ses représentations (`starts_on`, `starts_at`, `ends_at`, `timezone`, `place` : adresse, code INSEE et coordonnées, et `venue_id` du lieu connu à 100 m au plus), `contact_name` (aide à nommer le lieu), `attribution`, et `work_id` s'il est déjà catalogué ; `providers_failed: true` quand DATAtourisme n'a pas répondu (OEU-14, issue #77) |
| (en-tête) | toutes les routes | `X-Vulubu-Types: book,film,series,video,show` : les types connus de l'app. Sans cet en-tête (app antérieure à la v0.7.17), le serveur ne renvoie que livres, films et séries : listes, fil, classements, boîte de réception, synchronisation et compteurs du profil les omettent, une œuvre ou une fiche d'un autre type donne 404. De même, une app qui n'annonce pas `show` ne reçoit aucun spectacle |
| POST | `works/` | créer une œuvre (manuelle ou à partir d'un résultat externe) ; déclenche la récupération du visuel. Spectacle : `details` (genre, personnes, compagnie, durée, `url`) et `performances` (au moins une, chacune avec `id` choisi par l'app, `venue_id`, `hall`, `starts_on`, `starts_at`, `ends_at`, `timezone`), sinon `performance_required` ; pas de visuel à récupérer (OEU-19). `datatourisme_uuid` et `datatourisme_producer` sont posés par le serveur, jamais par l'app (`read_only` dans `details`) : un formulaire rempli depuis un résultat DATAtourisme est envoyé avec `datatourisme_uuid` à la racine ; le serveur relit la fiche (le plus souvent dans le cache de la recherche), vérifie que c'est un spectacle, pose l'uuid et le producteur et `source = datatourisme`, en gardant ce que l'utilisateur a saisi, et rattache la fiche au lieu d'une représentation situé dans la même commune à 100 m au plus. Si DATAtourisme ne répond pas ou si la fiche n'est pas un spectacle, le spectacle est créé sans (issue #77). Un spectacle ne se crée pas par `provider` et `external_id` (`show_needs_form`) : l'utilisateur complète toujours le formulaire. Une œuvre déjà cataloguée (même `id`, ou même `datatourisme_uuid`) est renvoyée (200), et les représentations nouvelles y sont ajoutées |
| POST | `works/{id}/performances/` | ajouter une représentation à un spectacle (OEU-18) : `{"id", "venue_id", "hall"?, "starts_on"?, "starts_at"?, "ends_at"?, "timezone"?}` ; idempotent sur `id` (201 puis 200) ; une représentation identique (même lieu, date et heure) renvoie l'existante (`already_exists`, 200) ; `not_a_show` pour un autre type |
| PATCH/DELETE | `works/{id}/performances/{performance_id}/` | modifier (`venue_id`, `hall`, `starts_on`, `starts_at`, `ends_at`, `timezone`, `canceled`, tous facultatifs) / supprimer une représentation : son créateur ou le staff, 403 sinon ; une modification qui la rend identique à une autre est refusée (`already_exists`) ; la dernière représentation d'un spectacle ne se supprime pas (`last_performance`) ; les fiches qui la citaient restent, sans représentation (issue #75) |
| GET/POST | `venues/?q=&city=` | lieux connus dont le nom ressemble à `q` (2 caractères au moins), filtrés par commune si `city` est donnée, 10 au plus (OEU-17) / créer un lieu `{"id"?, "name", "street_address"?, "postal_code"?, "city"?, "insee"?, "country"?, "latitude"?, "longitude"?, "website"?}` ; idempotent sur `id` ; `datatourisme_uuid` est posé par le serveur seulement, comme pour un spectacle (issue #77) |
| GET | `venues/nearby/?insee=&lat=&lon=` | le lieu connu le plus proche dans la commune, à 100 m au plus, ou 204 (OEU-17) |
| GET | `names/suggest/?role=playwright\|director\|cast\|performer\|opening_act\|company&q=` | saisie prédictive (OEU-16) : 10 noms au plus pour ce rôle (`[{"name", "uses"}]`, `uses` = nombre de spectacles qui le citent), `q` de 2 caractères au moins, sans accents ni casse, jamais un nom masqué ; aucun lien avec les comptes qui les ont saisis (issue #76) |
| GET | `works/{id}/` | œuvre avec ses détails et `stats` : les deux moyennes et le nombre de lecteurs ou de spectateurs, calculés sur les fiches partagées (amis ou publiques) des comptes actifs ; le nombre de lecteurs ne compte que les fiches terminées |
| PATCH | `works/{id}/` | OEU-18 : pour un spectacle, `{"details": {"playwrights"?, "directors"?, "cast_members"?, "performers"?, "opening_acts"?, "company"?, "url"?}}` sous la même règle (champ vide seulement, sauf pour le staff). OEU-10 : `{"details": {"publisher"?, "collection"?, "kind"?}}`, livre seulement (`not_a_book`) ; 403 sans fiche non supprimée sur ce livre, sauf pour le staff ; un utilisateur ne remplit qu'un champ vide (`already_set` sinon, une valeur vide est ignorée), le staff remplace ou efface ; renvoie l'œuvre comme le GET |
| GET | `works/{id}/entries/?cursor=` | fiches visibles sur cette œuvre (avec leur note partagée), les plus récentes d'abord |
| POST | `works/{id}/artwork/` | téléverser un visuel (VIS-4) |
| GET | `entries/?since=<curseur>` puis `&after=<next>` | mes fiches modifiées depuis le curseur, suppressions comprises (synchronisation) ; réponse `{results, cursor, next}`, chaque fiche avec son œuvre (`work`) et `deleted` |
| GET | `entries/{uuid}/` | une de mes fiches |
| PUT | `entries/{uuid}/` | créer ou remplacer une fiche (idempotent : 201 puis 200) ; la visibilité par défaut est celle du profil ; un `PUT` sur une fiche supprimée la restaure. `loans` (facultatif, livres seulement) : les prêts de la fiche, `{id, borrower, lent_on, returned_on}` avec le pseudo de l'emprunteur, créés ou mis à jour par `id` ; sans `loans`, ils restent tels quels ; un nouveau prêt à quelqu'un qui n'est pas un ami est refusé (400, message dans `errors.loans`). Une fiche renvoie ses prêts avec l'emprunteur (`pseudo`, `avatar_url`, `null` pour un compte supprimé) (FIC-8, issue #160) |
| DELETE | `entries/{uuid}/` | suppression logique |
| GET/POST | `bibliographies/` | mes bibliographies (dont je suis auteur), la plus récemment modifiée en premier, sans pagination (100 au plus) : titre, visibilité, auteurs, `work_count`, `covers` (4 vignettes au plus), tags / créer `{"title", "public_note"?, "private_note"?, "visibility"?, "tags"?}` → 201 et la bibliographie ; au-delà du plafond, `bibliography_limit` (BIB-2) |
| GET/PATCH/DELETE | `bibliographies/{id}/` | une bibliographie visible : titre, visibilité, note publique, auteurs, œuvres dans l'ordre (`items` : `work`, `position`, `comment`), `is_author`, `can_delete` ; la note privée et les tags seulement pour ses auteurs. `PATCH` (mêmes champs, tous facultatifs ; `tags` remplace la liste) : auteurs seulement, `not_author` sinon ; `DELETE` : créateur, ou tout auteur si le créateur est parti, `not_creator` sinon. 404 si elle n'est pas visible (BIB-2) |
| POST | `bibliographies/{id}/items/` | ajouter une œuvre à la fin `{"work_id", "comment"?}` → 201 et la bibliographie ; `already_there` (409) si elle y est déjà, `bibliography_full` au-delà de 50 (BIB-3) |
| PATCH/DELETE | `bibliographies/{id}/items/{work_id}/` | modifier le commentaire `{"comment"}` / retirer l'œuvre, les suivantes remontent (positions 0, 1, 2… sans trou) ; 404 si l'œuvre n'y est pas (BIB-3) |
| PUT | `bibliographies/{id}/items/order/` | nouvel ordre `{"work_ids": [...]}` : chaque œuvre de la bibliographie une fois et une seule, sinon 400 (BIB-3) |
| (paramètre) | `bibliographies/?work={id}` | chaque bibliographie de ma liste porte `contains_work` : sert à « Ajouter à une bibliographie » depuis la page de l'œuvre (BIB-3) |
| GET | `users/{pseudo}/bibliographies/` | les bibliographies d'un utilisateur que je peux voir (BIB-6) |
| GET | `feed/?type=` | fil des comptes suivis (pagination par curseur), filtrable par type |
| GET | `users/?q=` | recherche par début de pseudo (2 caractères au moins) |
| GET | `users/{pseudo}/`, `users/{pseudo}/entries/?type=&cursor=` | profil (nombres de fiches visibles par type, amis, abonnés, abonnements, `is_following`, `is_me`, `is_friend`, `friend_request` : `sent`, `received` ou `none`) et fiches visibles ; pseudo insensible à la casse |
| POST/DELETE | `users/{pseudo}/friend/` | SOC-11 : demander d'être ami (idempotent, 201 `{"state": "sent"}`, ou `{"state": "friends"}` s'il m'avait déjà demandé ou si nous sommes déjà amis ; `friend_self`, `blocked`, `too_soon` dans les 30 jours d'un refus) / annuler ma demande en attente ou retirer l'amitié (204, les abonnements restent) ; avec `?cancel=request`, annule seulement ma demande, jamais l'amitié (200 `{"state": "none"}`, ou `{"state": "friends"}` s'il l'avait acceptée entre-temps) : c'est ce qu'envoie « Demande envoyée » |
| GET | `me/friend-requests/`, `me/friend-requests/count/` | SOC-11 : les demandes d'ami reçues en attente, des plus récentes aux plus anciennes (200 au plus ; ni expéditeur inactif ni blocage) : `id`, `sender`, `created_at` / `{"pending"}`, le badge |
| POST | `friend-requests/{id}/accept/`, `friend-requests/{id}/decline/` | SOC-11 : accepter (amis, et abonné l'un à l'autre) / refuser, sans que l'expéditeur le sache (204 ; 404 si ce n'est pas une de mes demandes en attente) |
| POST/DELETE | `users/{pseudo}/block/` | bloquer (idempotent : 201 puis 200 ; supprime les abonnements, l'amitié et les demandes d'ami dans les deux sens) / débloquer (204) (SOC-8) |
| GET | `me/blocked/` | les comptes que j'ai bloqués |
| POST | `entries/{id}/share/` | SOC-12 : un nouveau lien public vers l'œuvre d'une de mes fiches (non supprimée), avec une copie de sa note partagée et de sa note personnelle : 201 `{"url", "expires_at"}` (30 jours) ; 404 si ce n'est pas une de mes fiches ; 60 par heure. La page `/s/<jeton>/` (hors API, sans compte) répond 410 une fois expirée, 404 inconnue |
| GET | `shared-entries/{id}/` | une fiche visible, sous la même forme que dans les listes (note partagée, ni avis ni tags) ; 404 si elle n'existe pas ou m'est cachée (visibilité, blocage, suppression), sans distinguer les cas |
| POST | `reports/` | signaler un utilisateur (`pseudo`), une fiche (`entry_id`), une recommandation reçue (`recommendation_id`) ou une œuvre (`work_id`, OEU-10), avec un motif (`spam`, `abuse`, `spoiler`, `other`, `wrong_info`) et un commentaire facultatif ; traité dans l'admin Django |
| POST/DELETE | `users/{pseudo}/follow/` | suivre (idempotent : 201 puis 200 ; se suivre soi-même → 400 `follow_self`) / ne plus suivre (204) |
| GET | `rankings/?type=book\|film\|series&period=month\|year\|all&by=objective\|personal\|count` | classements communautaires (`type` obligatoire) |
| GET | `app/version/` | dernière version Android (build, version), comme `android_version.py` dans batosurlo |
| GET | `admin/stats/?period=7d\|30d\|365d` | statistiques pour l'app d'admin (§ 6.4) ; réservé à `is_staff` (`IsAdminUser`) |
| GET | `admin/artwork/?type=&status=error\|none` | œuvres dont le visuel est absent ou en erreur |
| POST | `admin/artwork/{work_id}/retry/` | relancer la récupération d'un visuel |

Conventions :

- Pagination par curseur, 20 éléments par page : réponse `{results, next}`, `next` (opaque) à repasser en `cursor` ; tri du plus récent au plus ancien sur `(created_at, id)`.
- Erreurs au format `{"detail": "...", "code": "..."}`, avec les codes HTTP standards.
- Limitation de débit DRF : `works/lookup` à 30 requêtes par minute et par utilisateur (dont 10 pour `type=show`, à cause du quota de DATAtourisme), `names/suggest` et `venues/` à 60, authentification à 10 par minute et par IP.
- Les URL de visuel renvoyées sont absolues et immuables (nom de fichier = hash du contenu), donc cacheables indéfiniment.

## 6. Application Android

### 6.1 Socle technique (repris de batosurlo)

| Sujet | Choix |
|---|---|
| Langage / UI | Kotlin, Jetpack Compose, Material 3 |
| SDK | `minSdk 26`, `targetSdk` = le plus récent, Java 17 |
| Navigation | navigation-compose |
| Réseau | Retrofit + OkHttp + kotlinx-serialization (classes scellées pour les détails par type) |
| Persistance | Room (source de vérité locale) |
| Synchronisation | WorkManager (périodique et à la demande, contrainte réseau) |
| Images | Coil 3 (cache disque) |
| Jetons | stockage chiffré (EncryptedSharedPreferences / DataStore + Keystore) |
| Code-barres | Google Code Scanner (`play-services-code-scanner`) en v1, CameraX + ML Kit ensuite (OEU-3, OEU-7) |
| Modules | `:core` (modèles, client API, logique pure), `:app` (application publique) et `:admin` (application d'admin, § 6.4) |
| Package | `org.quiedeville.vulubu` ; admin : `org.quiedeville.vulubu.admin` |
| URL de l'API | `BuildConfig.API_BASE_URL`, lue par Gradle dans la propriété `vulubu.apiBaseUrl` (`gradle.properties`, `local.properties` ou `-P`). Défaut de la variante release : `https://vulubu.quiedeville.org/api/v1/`. En debug, on peut viser un serveur local (`http://10.0.2.2:8000/api/v1/`). Jamais en dur dans le code Kotlin. |
| Version | `android/app/version.properties` (major/minor/patch/build), incrémenté par `assembleDebug/Release` ; `-PskipVersionBump` en CI |

Dans `:core`, le type d'œuvre est une classe scellée (`Book`, `Film`, `Series`, `Video`, `Show`). Les écrans communs (liste, fiche, notes, classements) ne dépendent que du tronc commun ; seuls les blocs « caractéristiques » et « champs spécifiques » ont une variante par type.

### 6.2 Écrans

1. **Accueil / connexion** : « Continuer avec Google » (choix du pseudo au premier passage), inscription, connexion par e-mail, mot de passe oublié.
2. **Mes fiches** (écran d'accueil après connexion) : un bouton à deux états par type, *Livres / Films / Séries / Vidéos / Spectacles*, sans « Tout » (CLA-1, issue #96 ; le fil, les classements et les statistiques gardent leurs onglets *Tout / Livres / …*), filtre rapide par statut (*à lire / à voir*, *en cours*, *finis*), liste ou grille de visuels, tris et filtres, bouton « + ». La barre du haut ne garde que synchroniser, trier et filtrer.
3. **Ajouter** : choix du type (livre, film, série, vidéo, spectacle), puis champ de recherche ; pour une vidéo, un champ « Lien de la vidéo » et le bouton « Trouver la vidéo », sans saisie manuelle (OEU-11, OEU-12) ; pour un spectacle, deux champs, « Titre » et « Ville », tous deux obligatoires, et des résultats qui montrent genre, lieu et prochaines dates ; un résultat ou « introuvable ? saisir à la main » ouvre l'écran 15 (OEU-14) ; bouton scanner pour les livres ; résultats avec visuel, année et auteur ou réalisateur ; « introuvable ? saisir à la main ».
4. **Fiche (édition)** : œuvre en tête, statut, date de fin (vide par défaut), note objective (étoiles), note personnelle (cœurs), toutes deux facultatives, champs spécifiques au type (format, support et, pour le streaming, plateforme d'un nouveau visionnage (SOC-13), version, saisons vues, représentation d'un spectacle : une représentation passée et datée propose sa date comme date de fin, sans l'imposer), avis (« visible de vous seul »), note partagée (« visible de ceux qui voient la fiche »), tags, visibilité.
5. **Détail d'une fiche** : lecture seule ; dans la barre du haut, la page de l'œuvre, modifier et supprimer ; pour un livre, éditeur et collection avec un crayon tant que l'un manque (OEU-10, écran 14) ; en bas de l'écran, pour un livre, les liens « Acheter en librairie indépendante » (OEU-9), puis un bouton « Recommander » (SOC-10, écran 12), sauf pour une œuvre saisie hors ligne que le serveur ne connaît pas encore. Pour un livre, le prêt (FIC-8) : « Prêter » (liste de mes amis), ou « Prêté à &lt;pseudo&gt; depuis le &lt;date&gt; » et « Je l'ai récupéré », puis les prêts passés (« Prêté à &lt;pseudo&gt; du &lt;date&gt; au &lt;date&gt; »). Si un ami me l'a prêté, « Prêté par &lt;pseudo&gt; depuis le &lt;date&gt; », sans bouton (issue #170). Pour un film ou une série, le support suivi de la plateforme de mon dernier visionnage (« Streaming · Netflix », SOC-13).
6. **Œuvre** : visuel, caractéristiques du type, les deux moyennes communautaires, boutons *à lire / à voir* et *lu / vu* (ou « Dans votre liste : &lt;statut&gt; ») (SOC-9), pour un livre, éditeur et collection (crayon tant que l'un manque si le livre est dans ma liste, écran 14) et « Signaler une information erronée » (OEU-10), liens vers les librairies indépendantes pour un livre (OEU-9), pour un film ou une série, « J'ai regardé sur… » et les derniers visionnages (SOC-13), notes partagées des autres utilisateurs ; « Recommander » dans la barre du haut (SOC-10, écran 12). Pour une vidéo : miniature au format 16/9, plateforme et durée, bouton « Regarder sur… » (OEU-13), aussi sur les écrans 5 et 11. Pour un spectacle : genre, personnes avec leur libellé (« Mise en scène : », « Première partie : »…), compagnie, durée, lien « Page du spectacle » si son URL est connue, puis la liste des représentations (lieu et commune, salle, date et heure, « annulée »), les prochaines d'abord, les passées ensuite, avec « Ajouter une représentation » (OEU-18, en ligne : lieu connu ou nouveau, salle, date et heure) ; un crayon ouvre l'écran pour compléter les champs vides (personnes du genre, compagnie, URL) si le spectacle est dans ma liste, un champ rempli n'y est pas modifiable, « Signaler une information erronée » sinon ; mention « Données : DATAtourisme », du producteur et de la Licence Ouverte en bas de page (§ 7). Personnes et représentations aussi sur les écrans 5 et 11, la représentation de la fiche marquée « (vu) » ; sur l'écran 5, crayon et « Ajouter une représentation » seulement pour un spectacle déjà connu du serveur ; l'écran 11 n'a ni l'un ni l'autre.
7. **Fil** : fiches des comptes suivis, filtre par type ; dans la barre du haut, la boîte de réception des recommandations avec son badge (écran 13), qu'on retrouve aussi sur l'onglet *Fil* ; sur chaque fiche, le bouton divisé « + à lire / à voir ▾ » pour ajouter l'œuvre à ma liste (SOC-9). Toucher une fiche ouvre l'écran 11 ; le visuel et le titre ouvrent l'œuvre, l'auteur ouvre son profil.
8. **Classements** : mon top et top communautaire, par type.
9. **Profil** (moi ou un autre utilisateur) : statistiques par type, suivre, « Ajouter comme ami » / « Demande envoyée » / « Amis » (SOC-11), liste de ses fiches (avec le bouton divisé de SOC-9). Mon profil regroupe aussi les demandes d'ami reçues (écran 16, ouvert par une icône de la barre du haut qui porte leur badge, comme l'onglet *Profil* ; badge rafraîchi au retour dans l'app, à l'ouverture du profil et à chaque synchronisation demandée), la liste de mes amis (ouverte par leur nombre, à côté des abonnements et des abonnés ; chaque ligne ouvre la page de l'ami, où « Amis » retire l'amitié après confirmation), les réglages (écran 10) et se termine par « Se déconnecter » et le numéro de version.
10. **Réglages** (dans mon profil) : types d'œuvres de mon vulubu (un interrupteur par type, le dernier ne se coupe pas, CPT-7), rangés dans mon ordre, qu'une poignée à glisser et les boutons « Monter » / « Descendre » changent (issue #166), visibilité par défaut, langue, export, suppression du compte, à propos (avec les attributions des fournisseurs) ; la déconnexion et la version sont en bas de page.
11. **Fiche partagée** (ouverte depuis le fil, une page utilisateur ou la page d'une œuvre) : lecture seule ; auteur, œuvre, ajout rapide (SOC-9), éditeur et collection d'un livre (OEU-10, sans crayon), liens vers les librairies indépendantes pour un livre (OEU-9), statut et date, notes, format, support et plateforme du dernier visionnage de l'auteur (SOC-13), version, saisons vues, visibilité, note partagée et citation ; « Signaler » dans la barre du haut, sauf sur mes propres fiches.
12. **Recommander** (depuis la page d'une œuvre ou le détail d'une de mes fiches) : amis à cocher, message facultatif (compteur sur 280), « Envoyer » ; sans ami, un texte explique qu'il en faut un (SOC-10, SOC-11).
13. **Recommandations reçues** (depuis le fil) : expéditeur, date, œuvre (visuel, type, auteur ou réalisateur, année), message ; « Refuser » et « Accepter » (ou « Dans votre liste : &lt;statut&gt; » et « OK ») ; menu « Signaler » et « Bloquer &lt;pseudo&gt; ». Après le formulaire d'« Accepter », retour à cet écran.
14. **Compléter l'éditeur et la collection** (depuis le crayon des écrans 5 et 6) : un champ par valeur manquante ; une valeur déjà renseignée est affichée sans être modifiable, avec « Signaler une information erronée » ; en ligne seulement (message d'erreur hors ligne) ; après l'envoi, la copie locale de l'œuvre prend les nouvelles valeurs (OEU-10).
15. **Saisie d'un spectacle** (depuis l'écran 3) : titre, genre (liste), synopsis, durée, URL de la page du spectacle ; les champs de personnes du genre choisi (tous si aucun), chacun une liste de noms avec saisie prédictive (OEU-16) ; la liste des représentations, au moins une, chacune avec son lieu (saisie prédictive sur les lieux connus ou « Nouveau lieu », OEU-17), sa salle, sa date et ses heures (une heure demande une date, une fin un début) ; une nouvelle représentation reprend le lieu de la précédente ; « Enregistrer » crée le spectacle puis ouvre le formulaire d'une nouvelle fiche *à voir*, la représentation déjà choisie si le spectacle n'en a qu'une. Pré-rempli depuis un résultat DATAtourisme, l'écran signale ce qui vient de DATAtourisme et ce qui reste à saisir (personnes, nom du lieu), avec le crédit du producteur ; les dates de la fiche sont à cocher, la prochaine cochée, et seules les dates cochées deviennent des représentations ; une adresse n'est nommée qu'une fois pour toutes ses dates, le lieu connu à cette adresse déjà choisi, sinon le nom du contact de la fiche est proposé. Un résultat déjà catalogué ouvre directement le formulaire de fiche. Écran et pas boîte de dialogue, comme l'écran 14.
16. **Demandes d'ami reçues** (depuis mon profil) : pseudo et avatar de l'expéditeur, date ; « Accepter » et « Refuser » ; menu « Bloquer &lt;pseudo&gt; ». En ligne seulement (SOC-11).
17. **Types d'œuvres de mon vulubu** (premier lancement, tant que je n'ai pas choisi, CPT-7) : un carrousel, une carte par type (« Veux-tu voir des livres dans ton vulubu ? », illustrée d'un seul caractère), « Oui » / « Non » en bas de chaque carte, qui passent à la suivante ; au milieu, « Aimes-tu les brocolis ? », sans effet sur les réglages (une réponse différente pour oui et pour non) ; « Passer » garde tous les types. À la fin, le choix est enregistré et j'arrive sur mes fiches ; si j'ai tout refusé, le carrousel le dit et recommence.
18. **Livres prêtés et empruntés** (un seul bouton de mon profil, FIC-8) : deux onglets en tête, « Emprunts » (ouvert d'abord) puis « Prêts » ; l'onglet choisi reste quand je reviens d'une fiche.
    - **Emprunts** (issue #170) : les livres que mes amis m'ont prêtés, en cours (visuel, titre, prêteur, date), puis rendus (avec leurs deux dates) ; toucher un livre ouvre ma fiche (écran 5), ou l'œuvre (écran 6) si je n'en ai pas ; sans fiche, un bouton « à lire » l'ajoute à ma liste. Un prêteur qui a supprimé son compte s'affiche « un compte supprimé ». Lecture seule : seul le prêteur termine un prêt. Sur Android, la liste vient de la dernière synchronisation et se lit hors ligne.
    - **Prêts** : mes prêts en cours (visuel, titre, emprunteur, date), puis les prêts rendus (avec leurs deux dates) ; toucher un prêt ouvre la fiche (écran 5). Un emprunteur qui a supprimé son compte s'affiche « un compte supprimé ».

### 6.3 Hors ligne et synchronisation

- Toute écriture se fait d'abord dans Room, avec un indicateur `syncState` (`synced`, `pending`, `deleting`).
- Exception : les bibliographies (§ 3.8) passent directement par l'API, sans copie dans Room, en v1.
- Le worker de synchronisation envoie d'abord les lieux créés hors ligne (`POST venues/` avec l'identifiant choisi par l'app ; un lieu déjà connu remplace le local dans les représentations), puis les œuvres saisies à la main hors ligne (`POST works/` avec l'identifiant choisi par l'app, et pour un spectacle ses représentations ; si le serveur répond avec une œuvre déjà cataloguée, les fiches sont rattachées à celle-ci), puis les représentations ajoutées hors ligne à un spectacle connu (`POST works/{id}/performances/` ; si le spectacle l'a déjà sous un autre identifiant, même lieu, date et heure, les fiches passent à celle du serveur ; refusée pour de bon, par exemple son identifiant pris par un autre spectacle, elle est supprimée et les fiches qui la citaient n'ont plus de représentation), puis les fiches `pending` (`PUT`, idempotent) et les suppressions (`DELETE`), puis tire `entries/?since=`.
- Le curseur `since` est le `updated_at` de la dernière fiche reçue ; le serveur le recule d'une minute (les écritures concurrentes ne sont jamais perdues, l'app fusionne les doublons). Une page pleine renvoie `next`, à passer en `after` : la pagination se fait sur `(updated_at, id)`, sans recouvrement.
- Une fiche locale `pending` ou `deleting` n'est pas écrasée par la version tirée : elle est plus récente et sera envoyée au prochain passage. Une fiche refusée par le serveur (400) reste locale, avec la raison affichée sur la fiche.
- Une fiche jamais envoyée et supprimée est simplement effacée de Room. À la connexion d'un autre compte, les données locales sont effacées.
- Conflit : **la dernière écriture gagne** (`updated_at`). Une fiche n'est modifiée que par son auteur, donc les conflits ne surviennent qu'entre deux appareils du même utilisateur.
- Les visuels affichés sont gardés dans le cache disque de Coil. Ceux de *mes* fiches sont aussi copiés dans le stockage interne de l'app, pour rester disponibles hors ligne même après une purge du cache.
- Quand l'app connaît plus de types qu'à la synchronisation précédente (mise à jour qui ajoute les vidéos, puis les spectacles), la synchronisation suivante repart de zéro, pour recevoir les fiches que le serveur lui cachait.
- La recherche d'œuvres et le fil demandent le réseau, avec un message clair hors ligne. Une œuvre saisie à la main hors ligne est créée localement et rattachée au serveur à la synchronisation.

### 6.4 Application d'admin (`:admin`)

Application Android distincte, comme le module `:admin` de batosurlo. Elle n'est pas publiée sur le Play Store (distribution par Firebase App Distribution). Seuls les comptes `is_staff` peuvent s'y connecter : un compte ordinaire est refusé à la connexion, et le serveur renvoie 403 sur `admin/*`.

| ID | Fonction | Prio |
|---|---|---|
| ADM-1 | Tableau de bord : utilisateurs (total, nouveaux, actifs sur la période), fiches créées par type (par jour ou par semaine, graphique), œuvres au catalogue par type | M |
| ADM-2 | Visuels : répartition ok / aucun / erreur / en attente par type, taux de réussite par fournisseur (Open Library, Google Books, TMDB, OMDb, TVmaze) | M |
| ADM-3 | Liste des visuels absents ou en erreur, filtrable par type, avec relance de la récupération | S |
| ADM-4 | Top des œuvres par type (les plus lues ou vues, les mieux notées) sur la période | S |
| ADM-5 | File procrastinate : jobs en attente et en échec par queue | S |
| ADM-6 | Répartition des fiches par visibilité (privée / amis / publique) | S |
| ADM-7 | Versions à la connexion : connexions de l'app publiée sur la période, par niveau d'API Android et par version de l'app (« inconnue » si non envoyée ou mal formée). Aussi dans l'admin Django (lecture seule) et dans Munin (`vulubu_versions`, par tranches d'API sur 7 jours) | S |

- Graphiques avec Vico, comme dans batosurlo.
- Les statistiques sont calculées par des requêtes d'agrégation SQL et gardées en cache 5 minutes côté serveur. Elles ne contiennent aucune donnée de contenu des fiches privées : seulement des comptes.
- Les actions de modération (suspendre un compte, retirer un visuel) restent dans l'admin Django en v1.

### 6.5 Internationalisation

Comme dans batosurlo : la langue source est l'**anglais** (`res/values/strings.xml`), le français est dans `res/values-fr/`. Aucun texte non anglais dans `res/values/`. La complétude des traductions est vérifiée par `tools/check_android_strings.py` (hook et CI). Les libellés qui dépendent du type (« lu », « vu », « vue ») sont des chaînes distinctes, pas des concaténations. Côté serveur, les messages et e-mails passent par gettext (en, fr). Les métadonnées des films et des séries sont demandées à TMDB dans la langue de l'utilisateur (`fr-FR` ou `en-US`), avec le titre original en repli.

## 7. Exigences non fonctionnelles

| Sujet | Exigence |
|---|---|
| Performance | p95 inférieur à 300 ms sur les routes de lecture de l'API, hors `works/lookup`, à vérifier par Gatling ; liste de 500 fiches fluide (LazyColumn, pagination Room) |
| Sécurité | HTTPS obligatoire ; JWT access 15 min / refresh 30 jours avec rotation ; visibilité contrôlée côté serveur et testée ; images téléversées revérifiées (type réel, taille ≤ 5 Mo, ré-encodées) ; aucun secret dans le dépôt ; Semgrep en CI |
| Vie privée | RGPD : export, suppression du compte (fiches supprimées, œuvres du catalogue conservées sans `created_by`), pas de tracker tiers |
| Droits et attributions | couvertures d'Open Library et de Google Books, affiches et métadonnées de TMDB, OMDb et TVmaze, métadonnées et miniatures (en lien) de YouTube, Vimeo et Dailymotion, données des spectacles de DATAtourisme (Licence Ouverte Etalab 2.0 : mention « Source : DATAtourisme » et du producteur de la fiche sur la page d'un spectacle repris, et dans « À propos »), notices de livres de la BnF (Licence Ouverte Etalab 2.0 : « Source : BnF » sur la page d'un livre repris et dans « À propos », issue #88), dans le respect des conditions de chaque service ; l'app est gratuite et sans publicité, ce qui correspond à l'usage non commercial gratuit de TMDB (conditions à relire avant le lot L1) ; dans « À propos » : le logo TMDB et la mention « This product uses the TMDB API but is not endorsed or certified by TMDB », l'attribution de TVmaze (données sous licence CC BY-SA), d'Open Library et de Google Books |
| Disponibilité | l'application reste utilisable hors ligne pour ses propres fiches |
| Accessibilité | contentDescription sur les visuels et les notes (« note objective : 4 sur 5 »), tailles de police dynamiques, contraste Material 3 |

## 8. Serveur

- Code dans `server/` : `manage.py`, projet `server/vulubu/` (settings, urls, `android_version.py`), apps Django à côté. Les commandes se lancent depuis `server/` (`uv run python manage.py …`).
- Python 3.12+, Django, Django REST Framework, simplejwt, django-cors-headers, procrastinate (tâches de fond : visuels, e-mails, purges), Pillow, **PostgreSQL 18** (extensions `pg_trgm` et `unaccent`, à installer avant la première migration : voir le README). Dépendances gérées par uv, avec un `requirements.txt` épinglé pour la CI.
- Apps Django : `accounts`, `catalog` (œuvres, détails par type, visuels, lookup), `entries` (fiches), `bibliographies` (bibliographies, § 3.8), `social` (follow, feed, rankings), `stats` (API de l'app d'admin).
- Dans `catalog`, un **fournisseur** par source (`OpenLibraryProvider`, `GoogleBooksProvider`, `TmdbMovieProvider`, `TmdbTvProvider`, `OmdbProvider`, `TvmazeProvider`, `DatatourismeProvider`) derrière une interface commune (`search`, `details`, `artwork_url`). Une chaîne de fournisseurs par type, définie dans les settings. La recherche d'un spectacle reçoit aussi la ville (OEU-14) ; l'URL de base de DATAtourisme (`DATATOURISME_API_BASE_URL`, défaut `https://api.datatourisme.fr/v1`) est une valeur de configuration.
- Visuels sur le **disque local** du serveur (`MEDIA_ROOT/artwork/`, nom de fichier = hash du contenu), servis directement par nginx avec un cache long (`Cache-Control: immutable`). Ils sont inclus dans la sauvegarde du serveur, avec la base.
- `settings.dist.py` commité, `settings.py` local non commité ; variables `.env.example` (`DJANGO_SECRET_KEY`, `DB_*`, `SITE_URL`, `ALLOWED_HOSTS`, `GOOGLE_BOOKS_API_KEY`, `TMDB_API_TOKEN`, `OMDB_API_KEY`, `DATATOURISME_API_KEY`).
- Le domaine est une **valeur de configuration**, jamais écrite en dur dans le code. En production : `SITE_URL=https://vulubu.quiedeville.org` et `ALLOWED_HOSTS=vulubu.quiedeville.org`. Les URL absolues renvoyées par l'API (visuels, avatars) et les liens des e-mails sont construits à partir de `SITE_URL`.
- Queues procrastinate : `default` (e-mails, purges) et `artwork` (appels aux fournisseurs de métadonnées et de visuels).
- Déploiement comme batosurlo : gunicorn + service systemd + nginx (qui sert `/media/` directement). Fichiers dans `deploy/`.

## 9. Qualité, tests et CI

Le tout est calqué sur batosurlo.

### 9.1 Règles de dépôt (`CLAUDE.md` et hook `pre-commit`)

- Pas de commit sur `main` : toujours une branche `<type>/<description>` (`feat/…`, `fix/…`, `chore/…`). Le hook `.githooks/pre-commit` le bloque (`git config core.hooksPath .githooks`).
- Le hook vérifie aussi que `android/app/version.properties` et `server/vulubu/android_version.py` (dernière version publiée, exposée par `app/version/`) sont alignés.
- Si un `strings.xml` est en staging, le hook lance `tools/check_android_strings.py`.
- `version.properties` est toujours commité.
- `docs/gatling.md` est mis à jour à chaque ajout ou modification de scénario Gatling.

### 9.2 Tests serveur

- `manage.py test --parallel auto` sous `coverage` (`parallel = true`, puis `coverage combine`).
- Chaque app a ses tests : modèles, sérialiseurs, permissions et **matrice de visibilité** (privée / amis / publique × auteur / ami / abonné / autre / anonyme), synchronisation (`since`, suppressions, idempotence de `PUT`), tâches de visuel.
- **Les trois types sont testés** : création et dédoublonnage d'une œuvre par type, refus d'un champ spécifique hors de son type (contraintes et sérialiseurs), classements qui ne mélangent pas les types.
- Les routes `admin/*` sont testées pour vérifier qu'elles sont refusées à un compte non staff (403) et à un anonyme (401).
- **Les spectacles sont testés** : un spectacle sans représentation est refusé, une représentation sans lieu aussi ; champs de personnes refusés hors de leur genre ; dédoublonnage par uuid DATAtourisme (œuvre et lieu) ; fiche dont la représentation appartient à un autre spectacle refusée (clé composite) ; saisie prédictive alimentée à l'enregistrement et sans fuite d'identité.
- **Aucun appel réseau réel en test** : chaque fournisseur (Open Library, BnF, Google Books, TMDB, OMDb, TVmaze, YouTube, Vimeo, Dailymotion, DATAtourisme) est simulé avec des réponses enregistrées dans des fixtures JSON, XML et images, avec les cas 404, 429, 5xx, pixel de remplacement, délai dépassé, et clé absente (fournisseur sauté).
- Fixture `test_data` (livres, films et séries) pour Gatling et le développement local.

### 9.3 Tests Android

- Tests unitaires JVM : JUnit 4, MockK, kotlinx-coroutines-test ; ViewModels, repositories, logique de `:core` (validation ISBN, validation et moyennes des deux notes, champs spécifiques par type, tri et filtres, résolution de conflits).
- `:admin` : tests unitaires des ViewModels et de la mise en forme des statistiques ; refus d'un compte non staff.
- Couche réseau testée avec MockWebServer (sérialisation des trois types, erreurs, refresh du JWT).
- Room testé sous Robolectric (DAO, migrations).
- **Tests de navigation et d'UI Compose sous Robolectric**, dans le package `…ui.navigation`, isolés par la propriété Gradle `-Ppartition=nav|other` (deux jobs CI en parallèle, comme dans batosurlo). Le parcours d'ajout est testé pour chacun des trois types.
- Couverture JaCoCo (`jacocoTestReport`), commentée sur la PR.
- ktlint et Android Lint.

### 9.4 Workflows GitHub Actions

Toutes les actions sont épinglées par SHA (mises à jour par Renovate). Groupe de `concurrency` qui annule l'exécution précédente sur une PR.

| Workflow | Déclencheur | Contenu |
|---|---|---|
| `tests.yml` | push `main` et PR sur `server/**` (et le workflow lui-même) ; `working-directory: server` | service PostgreSQL, install des dépendances (avec cache pip), `migrate`, `compilemessages`, tests + coverage, commentaire de couverture sur la PR |
| `android.yml` | push `main` et PR sur `android/**` | job `i18n-strings`, puis `build-app` (assembleDebug, tests `partition=other`, JaCoCo + commentaire PR, ktlint, lint, rapports en artefacts) ; job `build-admin` (assembleDebug, tests, ktlint, lint) ; job `navigation-tests` (`partition=nav`) en parallèle |
| `semgrep.yml` | PR, push `main`, manuel | règles `.semgrep/` ; sur une PR, seuls les nouveaux résultats bloquent (`--baseline-commit`) ; sur `main`, scan complet non bloquant |
| `gatling.yml` | PR sur `server/**` ou `gatling/**` | serveur Django + fixtures, `mvn gatling:test -DbaseUrl=…`, résultats (OK/KO, moyenne, p95, p99) en commentaire épinglé sur la PR |
| `release.yml` | push `main` | lit `version.properties` et crée le tag et la release GitHub `vX.Y.Z` s'ils n'existent pas |

### 9.5 Tests de charge (Gatling)

- Projet Maven dans `gatling/`, `baseUrl` toujours passé par `-DbaseUrl=…`, jamais en dur.
- Scénarios v1 : connexion + chargement de « Mes fiches », synchronisation (`PUT` + `GET since`), fil, page d'une œuvre (des trois types), classements par type. `works/lookup` est exclu (il dépend d'API externes) ou fait avec un fournisseur simulé.
- Seuils d'échec : 0 % de KO, p95 inférieur à 300 ms.

### 9.6 Dépendances

Renovate : exécution hebdomadaire le mardi matin (Europe/Paris, `"schedule": ["* 0-5 * * 2"]`), mises à jour mineures groupées, 7 jours d'ancienneté minimum pour pip, mises à jour majeures soumises à approbation dans le Dependency Dashboard.

## 10. Lots de livraison

| Lot | Contenu | Critère de fin |
|---|---|---|
| L0 | Squelette du monorepo, CI complète au vert (tests vides), hook, Renovate, Semgrep | PR verte sur tous les workflows |
| L1 | Comptes (CPT-1 à 4) ; catalogue des trois types, lookup et visuels côté serveur (OEU-1, 2, 4, 5, 6 ; VIS-1 à 3) | tests serveur et visibilité OK pour les trois types |
| L2 | App : connexion, ajout d'une œuvre des trois types (recherche, scan pour les livres), fiche avec champs spécifiques dont les saisons vues (FIC-7), « Mes fiches » hors ligne + synchronisation (OEU-3 ; FIC-1, 2, 5, 6 ; CLA-1, 2) | utilisable seul, de bout en bout, pour les trois types |
| L3 | Social : follow, fil, page d'une œuvre, page utilisateur (SOC-1 à 4) ; RGPD (CPT-6) ; app d'admin, tableau de bord et visuels (ADM-1, 2) | bêta fermée (Firebase App Distribution) |
| L4 | Souhaitables : top personnel, statistiques, classements communautaires, Google Sign-In, blocage/signalement, admin (ADM-3 à 6) | publication sur le Play Store |

## 11. Décisions et questions ouvertes

### 11.1 Décisions

| # | Date | Sujet | Décision |
|---|---|---|---|
| 1 | 2026-12-26 | Récupération des visuels | Par le **serveur**. L'image est stockée une seule fois par œuvre et partagée entre tous les utilisateurs ; l'app la met en cache localement (§ 3.4). |
| 2 | 2026-12-26 | Notes | **Deux notes par fiche**, une **objective** et une **personnelle**, **entières de 0 à 5**, pour les trois types. Pas de critères secondaires. |
| 3 | 2026-12-26 | Modèle social | Abonnements **asymétriques** (SOC-1) |
| 4 | 2026-12-26 | Visibilité par défaut | **Privée** (§ 3.5, § 3.7) |
| 5 | 2026-12-26 | Package Android | `org.quiedeville.vulubu` (admin : `org.quiedeville.vulubu.admin`) |
| 6 | 2026-12-26 | Disposition du serveur | Dans **`server/`** (§ 2, § 8) |
| 7 | 2026-12-26 | Administration | App Android **`:admin`** avec des statistiques (§ 6.4) ; l'admin Django reste pour la modération |
| 8 | 2026-12-26 | Stockage des médias | **Disque local** servi par nginx (§ 8) |
| 9 | 2026-12-26 | Domaine | `vulubu.quiedeville.org`, défini en configuration (`SITE_URL` et `ALLOWED_HOSTS` côté serveur, `vulubu.apiBaseUrl` côté Android, `-DbaseUrl` pour Gatling) |
| 10 | 2026-12-26 | Seuil des classements communautaires | **2 fiches partagées** au lancement, réglable par `RANKINGS_MIN_ENTRIES` (SOC-5) |
| 11 | 2026-12-26 | Types d'œuvres | **Livres, films et séries**, avec des fiches gérées de la même façon et des caractéristiques propres à chaque type (§ 3.2) |
| 12 | 2026-12-26 | Usage | **Gratuit et sans publicité** : usage non commercial, compatible avec les conditions de TMDB (attribution dans « À propos ») |
| 13 | 2026-12-26 | Granularité des séries | **Une fiche par série**, avec le champ « saisons vues » (FIC-7, indispensable) |
| 14 | 2026-12-26 | Mini-séries et téléfilms | Rangés dans *série* et *film*, comme dans TMDB |
| 15 | 2026-12-26 | Notes facultatives | Les deux notes sont **facultatives** à l'ajout d'une œuvre ; *non notée* (`NULL`) est distinct de 0 et n'entre dans aucune moyenne (§ 3.5). Remplace en partie la décision 2 |
| 16 | 2026-12-26 | Date de fin facultative | La date de fin est **facultative** et **vide par défaut** (plus de pré-remplissage à la date du jour) (§ 3.5) |
| 17 | 2026-12-26 | Statut *à lire / à voir* | Nouveau statut **à lire** (livre) / **à voir** (film, série), **statut par défaut** d'une nouvelle fiche à la place de *fini* ; une fiche dans ce statut n'a pas de date de fin (FIC-3) |
| 18 | 2026-12-26 | Périmètre | L'application recense les œuvres **à lire / à voir** et **en cours**, pas seulement celles **lues ou vues** (§ 1) |
| 19 | 2026-12-27 | Périodes des classements | Fenêtres **glissantes** : « mois » = les 30 derniers jours, « année » = les 365 derniers jours, ou depuis toujours (SOC-5) |
| 20 | 2026-12-27 | Avis privé, note partagée | L'**avis** devient **visible de son seul auteur**. Une nouvelle **note partagée** (texte libre, facultatif) est ce que voient les autres quand la fiche est partagée. Les avis déjà écrits restent privés : ils ne sont pas recopiés dans la note partagée (§ 3.5, § 3.7) |
| 21 | 2026-12-27 | Connexion Google | Le serveur vérifie le jeton d'identité (signature, émetteur, expiration, audience = Client ID **Web**) et exige une adresse vérifiée par Google. L'identité est retrouvée par le `sub` Google ; sinon elle est **reliée au compte qui a la même adresse** ; si cette adresse n'avait jamais été vérifiée chez vulubu, le mot de passe de ce compte est supprimé (celui qui l'a créé n'en est peut-être pas le propriétaire). Un compte créé avec Google n'a pas de mot de passe : sa suppression demande le pseudo |
| 22 | 2026-12-27 | Paquet de la version debug | `org.quiedeville.vulubu.debug` : Google Cloud n'accepte qu'un client OAuth Android par nom de paquet, et chacun n'a qu'un SHA-1 |
| 23 | 2026-12-27 | Publication | Bundle signé construit par le workflow *Play Store bundle* et envoyé à la main dans la Play Console, avec *Play App Signing* ; politique de confidentialité et page de suppression du compte servies par le serveur (`accounts/privacy/`, `accounts/delete/`) ; procédure dans [play-store.md](play-store.md) |
| 24 | 2026-12-27 | Ajout rapide d'une œuvre (issue #31) | Sur la page d'une œuvre et sur les fiches des autres, *à lire / à voir* ou *lu / vu* crée la fiche en un geste (SOC-9). *Lu / vu* ne met **pas** de date de fin : la décision 16 vaut aussi ici, la date se complète par « Modifier ». Mon statut pour une œuvre vient des fiches de la **base locale** de l'app, pas d'un champ `my_status` ajouté à l'API : il marche hors ligne et change dès l'ajout. Sur la page d'une œuvre, l'ajout n'est que dans l'en-tête : les fiches affichées dessous portent toutes sur la même œuvre |
| 25 | 2026-12-27 | Signalement hors des listes (issue #34) | Le bouton « Signaler » quitte les fiches des listes (fil, pages utilisateur, page d'une œuvre), où il se répétait. Toucher une fiche ouvre un écran **Fiche partagée** (écran 11), d'où on la signale ; « Signaler ce compte » reste sur la page utilisateur. L'écran charge la fiche par une route dédiée, `GET shared-entries/{id}/`, avec la même règle de visibilité que les listes |
| 26 | 2026-12-27 | Bouton d'ajout rapide des fiches | Sur les fiches des listes, le « + » seul (peu lisible) devient un **bouton divisé** Material 3 (`SplitButtonLayout`, taille très petite, contour) : « + à lire / à voir » ajoute en un geste, la flèche ouvre *lu / vu*. Composant marqué expérimental (`ExperimentalMaterial3ExpressiveApi`) : à surveiller lors des mises à jour de Compose |
| 27 | 2026-12-27 | Versions à la connexion (issue #37) | Pour choisir le minSdk et voir la vitesse des mises à jour, chaque connexion réussie de l'**app publiée** (mot de passe ou Google) enregistre le jour, la version de l'app et le niveau d'API Android, **sans aucun lien avec le compte** (ni utilisateur, ni IP, ni appareil, ni heure). Une ligne par connexion ; le rafraîchissement du jeton n'est pas compté, au prix de chiffres en retard sur les mises à jour (un utilisateur fidèle se reconnecte rarement). L'app d'admin et les versions debug n'envoient rien. En-têtes dédiés plutôt que le `User-Agent`, que nginx journalise avec l'IP. Lecture : ADM-7, admin Django, Munin ([data-model.md](data-model.md) § 11) |
| 28 | 2026-12-27 | Recommander une œuvre (issue #33) | Entre **abonnements mutuels** seulement, jamais en cas de blocage, pour ne pas ouvrir un canal de spam. Boîte de réception **dans l'app** (badge sur l'onglet *Fil* et icône dans sa barre), sans notification push. L'acceptation est **déduite côté serveur** : toute fiche du destinataire pour l'œuvre qui arrive au serveur accepte ses recommandations en attente ; cela marche hors ligne (la fiche est synchronisée plus tard) et quel que soit le chemin d'ajout ; en attendant, l'app masque la recommandation acceptée. Envoi à plusieurs : les doublons en attente sont ignorés, mais un pseudo non mutuel ou le plafond quotidien (20 destinataires sur 24 h glissantes) refusent tout l'envoi. Le message (280 caractères) peut être signalé, et l'expéditeur bloqué, depuis la boîte de réception. Les recommandations répondues sont gardées (traces pour la modération). Le choix des destinataires est un écran et non une boîte de dialogue : place pour le clavier et une longue liste, et Robolectric ne sait pas tester un champ de saisie dans une boîte de dialogue. Ajouté ensuite au détail de mes propres fiches (écran 5) : on recommande surtout ce qu'on a lu ou vu, et la page de l'œuvre n'était qu'à un geste de plus, peu visible |
| 29 | 2026-12-27 | Acheter en librairie indépendante (issue #42) | Deux plateformes au départ, Librairies indépendantes (Syndicat de la librairie française) et Place des Libraires, dont les pages produit se construisent avec l'ISBN-13. La liste est une donnée de `:core` et pas de l'interface : ajouter une plateforme est une entrée ; la faire venir du serveur (sans nouvelle version de l'app) reste pour plus tard. Les noms des plateformes sont des marques, non traduits ; seul le titre de la section l'est (anglais et français : l'app n'a pas encore d'espagnol). Ouverture dans un Custom Tab (`androidx.browser`) : l'utilisateur garde ses cookies et son panier du navigateur, sans WebView |
| 30 | 2026-12-27 | Éditeur et collection d'un livre (issue #39) | Première correction du catalogue partagé par les utilisateurs, volontairement étroite : seulement l'éditeur et la collection d'un livre, seulement pour combler un vide, seulement par quelqu'un qui a le livre dans sa liste. Remplacer une valeur (qui peut être juste pour une autre édition) reste aux modérateurs, sur signalement (nouvelle cible : l'œuvre, nouveau motif `wrong_info`). La collection vient de `series_name` d'Open Library, qui désigne souvent une série d'histoires (« Dune Chronicles ») plutôt qu'une collection d'éditeur : accepté, un modérateur corrige au besoin. Saisie dans un écran et pas une boîte de dialogue (comme la décision 28). Libellés en anglais et en français seulement : l'app n'a pas encore d'espagnol |
| 31 | 2026-12-27 | Vidéos (issue #17) | Trois plateformes aux liens stables (YouTube, Vimeo, Dailymotion), reconnues par motif d'URL ; une vidéo n'existe que par son lien, sans saisie manuelle. YouTube Data API facultative (1 unité de quota par vidéo) : sans clé ou hors quota, oEmbed suffit pour créer l'œuvre, la durée et la date viennent à la vérification de nuit. Miniature en lien, jamais stockée. Une tâche de nuit (3 h 30, 200 vidéos, les moins récemment vérifiées d'abord) marque les vidéos supprimées ou privées sans les retirer : les fiches restent. Les anciennes apps plantent sur un type inconnu : le serveur filtre selon l'en-tête `X-Vulubu-Types` plutôt que d'imposer une mise à jour. Les fiches d'une vidéo ont les quatre statuts et aucun champ propre |

| 32 | 2026-12-27 | Bibliographies (issue #59) | Listes d'œuvres du catalogue, **co-éditées** par des utilisateurs (pas des noms libres), ordonnées, avec un commentaire par œuvre et **50 œuvres au plus**, plafond tenu par la base (positions de 0 à 49, uniques). Visibilité à **deux niveaux** seulement (*privée*, *publique*). La note privée et les tags appartiennent à la bibliographie et sont partagés par ses auteurs ; les tags sont séparés de ceux des fiches. En ligne seulement en v1, pour éviter les conflits de synchronisation entre co-auteurs. Nouvelle app Django `bibliographies`. L'onglet remplace *Classements* dans la barre du bas |
| 33 | 2026-12-27 | Spectacles (issue #74) | Nouveau type d'œuvre `show`, pour profiter des fiches, notes, recommandations et bibliographies sans rien changer. **Une œuvre par spectacle**, tournée comprise : le **lieu** est porté par chaque **représentation**, pas par le spectacle, et seuls le titre et une représentation avec son lieu sont obligatoires (la date est facultative). Lieu partagé entre spectacles (table à part), parce qu'il est réutilisé et dédoublonné, alors que les personnes restent des libellés (`text[]`), comme pour les films. Pour la saisie prédictive, un **dictionnaire de noms par rôle** plutôt qu'une recherche dans les tableaux. Recherche dans **DATAtourisme** par bout du titre **et** ville, côté serveur (clé, quota de 1 000 requêtes par heure, cache de 24 heures) : constaté sur 100 fiches `TheaterEvent`, DATAtourisme donne titre, dates, adresse géolocalisée et producteur, rarement le genre exact (le type `TheaterEvent` manque à Brest, où les pièces sont des `ShowEvent`), et jamais le nom du lieu ni les personnes. Genre (`kind`) en liste ouverte, à allonger ; les champs de théâtre servent aussi à l'opéra et à la comédie musicale. Pas d'image DATAtourisme en v1 (crédits et dates de fin de droits à respecter) |

| 34 | 2026-12-30 | Amis et abonnements (issue #15) | Deux relations : **suivre**, libre et immédiat, qui ne montre que les fiches *publiques* ; **être amis**, sur une demande que l'autre **accepte**. Le niveau de visibilité *abonnés* devient *amis* : il ouvrait les fiches à quiconque s'abonnait, sans l'accord de l'auteur. Accepter rend aussi abonné l'un à l'autre, pour que les amis se retrouvent dans le fil. Un refus est **silencieux**, comme pour les recommandations, et une nouvelle demande attend **30 jours**. Les recommandations (SOC-10) passent des abonnements mutuels aux amis. **Aucune amitié au départ** : les fiches *abonnés* deviennent des fiches *amis* que seul leur auteur voit jusqu'aux premières amitiés acceptées ; rien ne devient plus visible qu'avant. Les apps l'annoncent une fois, au premier lancement après la mise à jour. **Pas de compatibilité** pour les apps Android déjà installées (la valeur `followers` disparaît de l'API) : le serveur, l'app Android et la webapp sont publiés ensemble. Tables `social_friendship` (une ligne par paire, plus petit id d'abord) et `social_friend_request` (une ligne par sens, refusée gardée pour le délai) |
| 35 | 2026-12-30 | Partager hors de vulubu (issues #126 et #128) | Seulement les fonctions de partage **standard** (feuille de partage Android, Web Share API), sans SDK tiers (Snap Kit, Facebook…) ni raccourci par réseau : chaque messagerie installée apparaît d'elle-même dans la feuille. Seule exception, la webapp dans un navigateur **sans** feuille de partage (Firefox, Chrome sur ordinateur) propose, à côté de « Copier le message », l'URL de partage des réseaux qui en ont une (WhatsApp, issue #127). Le message ne dit **pas le statut** (une seule formulation pour toutes les fiches). Les pages des œuvres demandant un compte, le lien mène à une **page publique** rendue par Django (balises Open Graph pour l'aperçu dans les messageries), servie sous `/s/` : un jeton de 8 caractères par partage, **valable 30 jours**, qui fige la note partagée et la note personnelle au moment du partage. Table `social_share_link`, purgée chaque nuit |
| 36 | 2026-12-30 | Boutons de type dans « Mes fiches » (issue #96) | Des **boutons à deux états**, un par type, à la place des onglets : on combine les types (livres et films, par exemple), ce que des onglets exclusifs ne permettent pas. Pas de bouton « Tout » : tous enfoncés le remplacent, et il n'y a jamais aucun type (le dernier enfoncé ne se relâche pas). L'appui long, « ce type seul » puis « tous de nouveau », évite de relâcher les autres un par un. La combinaison est une préférence d'affichage de l'appareil (`SharedPreferences` sur Android, `localStorage` dans la webapp), pas une donnée du compte. Plus tard, seuls les types que j'utilise auront un bouton (issue #95) |
| 37 | 2026-12-31 | Types d'œuvres de mon vulubu (issue #146) | Le choix est une donnée du **compte** (`work_types`), pas de l'appareil : il suit l'utilisateur sur Android, la webapp et après une réinstallation. `null` tant qu'il n'a pas choisi : tous les types, et le **carrousel** au prochain lancement, y compris pour les comptes existants ; passer le carrousel garde tous les types. Une carte par type (« Veux-tu voir des livres dans ton vulubu ? », Oui / Non), illustrée d'un seul caractère pour rester compacte, et au milieu une carte « Aimes-tu les brocolis ? » sans effet sur les réglages. Tout refuser redemande : au moins un type. Un type retiré est filtré **par le serveur** dans ce que les autres voient de moi (`visible_entries`) et dans mes listes venues des autres (fil, pages des autres et leurs compteurs, recommandations reçues et leur badge) ; les apps filtrent mes propres fiches, toujours synchronisées en entier. Un lien direct vers une œuvre ou une fiche partagée s'ouvre toujours. Les chiffres anonymes (moyennes, classements) ne changent pas. La webapp ne propose pas encore les spectacles (#107) : son carrousel et ses réglages n'en parlent pas, et gardent le choix fait sur Android |
| 38 | 2027-01-01 | Prêt d'un livre (issue #160) | Un prêt est une **ligne à part** (`entries_loan`), pas un champ de la fiche : les prêts rendus restent, pour l'historique de la fiche et la liste « Livres prêtés ». Il voyage **avec la fiche** (`loans` dans `entries/`), comme les tags : la synchronisation hors ligne de la fiche suffit. **Livres seulement**, datés du jour. L'emprunteur est un ami au moment du prêt ; le prêt reste si l'amitié cesse ou après un blocage (le livre est toujours chez lui) ; sa suppression de compte laisse « un compte supprimé » jusqu'au retour. Seul le prêteur voit ses prêts. **Modifiée le 2027-01-01 (issue #170)** : l'emprunteur voit aussi les prêts qu'on lui fait, en cours et rendus, en lecture seule, même après la fin de l'amitié ou un blocage ; le prêt garde son œuvre (`work_id`) et survit à la suppression du compte du prêteur (« un compte supprimé »), mais pas à la suppression de sa fiche par le prêteur ; un livre sans fiche chez l'emprunteur se propose « à lire » |
| 39 | 2027-01-01 | Ordre des types d'œuvres (issue #166) | L'ordre est une donnée du **compte** (`work_types_order`), à part du choix des types (`work_types`) : un type retiré garde sa place et y revient. Il décide de l'affichage **et** du type choisi par défaut (ajout, classements, statistiques), partout où des types sont listés pour moi, y compris sur les contenus des autres (fil, classements, pages des utilisateurs). On le change seulement dans les réglages du profil (pas d'appui long sur les boutons de types). Enregistré entier : chaque type une fois, ceux qui manquent à la fin ; une app qui ne connaît pas un type le laisse à sa place en rangeant les autres |
| 40 | 2027-01-01 | Couvertures de la BnF et nouveaux essais (issue #174) | Le catalogue de la BnF montre des couvertures fournies par les **éditeurs** : elles ne sont pas sous la Licence Ouverte des notices, et aucune licence n'est accordée. vulubu les utilise comme celles d'Open Library : une copie stockée, montrée pour l'œuvre, avec `bnf` comme fournisseur. Elles passent en premier pour un livre venu de la BnF, en dernier pour les autres (trouver l'ark par l'ISBN coûte un appel de plus). Une œuvre sans visuel a 3 essais ultérieurs (1, 7 et 30 jours), à une heure tirée au hasard, par des tâches procrastinate planifiées plutôt qu'un lot nocturne |

### 11.2 Questions ouvertes

Aucune pour l'instant.

## 12. Historique des versions

Chaque version précédente est archivée telle quelle dans [specifications-history/](specifications-history/), pour suivre l'évolution du document.

| Version | Date | Changements | Archive |
|---|---|---|---|
| v0.5 | 2026-12-26 | Livres, films et séries ; deux notes obligatoires ; date de fin pré-remplie ; statut *fini* par défaut | [specifications-v0.5.md](specifications-history/specifications-v0.5.md) |
| v0.6 | 2026-12-26 | Notes et date de fin facultatives ; statut *à lire / à voir* par défaut ; périmètre élargi aux œuvres à lire / à voir et en cours (décisions 15 à 18) | [specifications-v0.6.md](specifications-history/specifications-v0.6.md) |
| v0.7 | 2026-12-27 | Avis privé et note partagée (décision 20) ; périodes glissantes des classements (décision 19) ; routes du blocage et du signalement (SOC-8) ; ce tableau d'historique | [specifications-v0.7.md](specifications-history/specifications-v0.7.md) |
| v0.8 | 2026-12-27 | Connexion Google (CPT-5, décision 21) ; paquet de la version debug (décision 22) ; publication sur le Play Store et pages publiques (décision 23) | [specifications-v0.8.md](specifications-history/specifications-v0.8.md) |
| v0.9 | 2026-12-27 | Déconnexion et version déplacées de la barre de « Mes fiches » vers le bas du profil (écrans 2, 9 et 10, issue #16) | [specifications-v0.9.md](specifications-history/specifications-v0.9.md) |
| v0.10 | 2026-12-27 | Ajout rapide à ma liste depuis la page d'une œuvre et les fiches des autres (SOC-9, écrans 6, 7 et 9, décision 24, issue #31) | [specifications-v0.10.md](specifications-history/specifications-v0.10.md) |
| v0.11 | 2026-12-27 | Signalement d'une fiche depuis son écran et plus depuis les listes ; écran *Fiche partagée* et route `shared-entries/{id}/` (SOC-8, écrans 7 et 11, § 5, décision 25, issue #34) | [specifications-v0.11.md](specifications-history/specifications-v0.11.md) |
| v0.12 | 2026-12-27 | Ajout rapide des fiches par un bouton divisé au lieu du « + » (SOC-9, écrans 7 et 9, décision 26) | [specifications-v0.12.md](specifications-history/specifications-v0.12.md) |
| v0.13 | 2026-12-27 | Versions de l'app et d'Android à la connexion, anonymes (ADM-7, § 5, décision 27, issue #37) | [specifications-v0.13.md](specifications-history/specifications-v0.13.md) |
| v0.14 | 2026-12-27 | Recommander une œuvre à un abonnement mutuel ; boîte de réception et badge (SOC-10, SOC-8, § 5, écrans 6, 7, 12 et 13, décision 28, issue #33) | [specifications-v0.14.md](specifications-history/specifications-v0.14.md) |
| v0.15 | 2026-12-27 | « Recommander » aussi depuis le détail de mes fiches (SOC-10, écrans 5 et 12, décision 28) | [specifications-v0.15.md](specifications-history/specifications-v0.15.md) |
| v0.16 | 2026-12-27 | Liens d'achat en librairie indépendante pour les livres (OEU-9, écrans 5, 6 et 11, hors périmètre précisé, décision 29, issue #42) | [specifications-v0.16.md](specifications-history/specifications-v0.16.md) |
| v0.17 | 2026-12-27 | Éditeur et collection d'un livre : saisie, affichage, complément d'un champ vide, signalement d'une information erronée (OEU-10, SOC-8, § 5, écrans 5, 6, 11 et 14, décision 30, issue #39) | [specifications-v0.17.md](specifications-history/specifications-v0.17.md) |
| v0.18 | 2026-12-27 | Type vidéo : YouTube, Vimeo, Dailymotion, ajout par lien ou par partage, bouton « Regarder sur… », vérification de nuit, filtrage des anciennes apps (§ 3.2, OEU-11 à 13, VIS-6, § 5, § 6.3, écrans 2, 3, 5, 6 et 11, décision 31, issue #17) | [specifications-v0.18.md](specifications-history/specifications-v0.18.md) |
| v0.19 | 2026-12-27 | Bibliographies : liste d'œuvres co-éditée, ordonnée et commentée, notes publique et privée, tags, recherche ; onglet à la place de *Classements* (§ 3.8, § 4, § 8, décision 32, issues #59 et #60) | [specifications-v0.19.md](specifications-history/specifications-v0.19.md) |
| v0.20 | 2026-12-27 | API des bibliographies : création, lecture, modification, suppression, bibliographies d'un utilisateur, export RGPD ; plafond de 100 par auteur, suppression par le créateur (BIB-2, BIB-6, § 3.8, § 5, issue #61) | [specifications-v0.20.md](specifications-history/specifications-v0.20.md) |
| v0.21 | 2026-12-27 | Œuvres d'une bibliographie : ajout, commentaire, retrait, réordonnancement, et bibliographies qui contiennent déjà une œuvre (BIB-3, § 3.8, § 5, issue #62) | [specifications-v0.21.md](specifications-history/specifications-v0.21.md) |
| v0.22 | 2026-12-27 | Spectacles : type `show`, représentations et lieux, recherche DATAtourisme par titre et ville, saisie prédictive des personnes, écran 15 (§ 1, § 3.2, OEU-14 à 19, § 3.5, § 4, § 5, § 6, § 7, § 8, § 9.2, décision 33, issues #74 à #80) | [specifications-v0.22.md](specifications-history/specifications-v0.22.md) |
| v0.23 | 2026-12-27 | Spectacles côté serveur : modification et suppression d'une représentation par son créateur ou le staff ; `datatourisme_uuid` posé par le serveur seulement ; fuseau d'une représentation et pays d'un lieu dans l'API (§ 5, issue #75) | [specifications-v0.23.md](specifications-history/specifications-v0.23.md) |
| v0.24 | 2026-12-27 | Saisie prédictive des noms : masquage d'un nom par l'équipe, réponse de `names/suggest/` (OEU-16, § 5, issue #76) | [specifications-v0.24.md](specifications-history/specifications-v0.24.md) |
| v0.25 | 2026-12-27 | DATAtourisme côté serveur : réponse de la recherche d'un spectacle (`place`, `venue_id`, `contact_name`, `attribution`), vérification de la fiche à la création (`datatourisme_uuid` à la racine, création sans fiche si DATAtourisme ne répond pas), lieu rattaché à la fiche, pause après 429, classes filtrées ; URL de la page du spectacle (`url`), préremplie depuis DATAtourisme (§ 3.2, § 3.3, § 5, § 9.2, issue #77) | [specifications-v0.25.md](specifications-history/specifications-v0.25.md) |
| v0.26 | 2026-12-28 | Synchro des spectacles côté app : une représentation que le spectacle a déjà prend la place de la locale, une représentation refusée pour de bon est supprimée et les fiches qui la citaient n'en ont plus (§ 6.3, issue #78) | [specifications-v0.26.md](specifications-history/specifications-v0.26.md) |
| v0.27 | 2026-12-28 | Saisie d'un spectacle côté app : la date d'une représentation passée proposée comme date de fin (écran 4), lieu repris d'une représentation à l'autre (écran 15, issue #79) | [specifications-v0.27.md](specifications-history/specifications-v0.27.md) |
| v0.28 | 2026-12-28 | Recherche d'un spectacle côté app : dates DATAtourisme à cocher, un lieu par adresse, nom du contact proposé, résultat déjà catalogué vers la fiche (écrans 3 et 15, issue #79) | [specifications-v0.28.md](specifications-history/specifications-v0.28.md) |
| v0.29 | 2026-12-28 | Page d'un spectacle côté app : ordre des représentations, représentation vue, écran pour compléter les champs vides, ajout d'une représentation en ligne (écrans 5, 6 et 11, OEU-18, issue #80) ; l'affiche téléversée (VIS-4) passe à l'issue #90 | [specifications-v0.29.md](specifications-history/specifications-v0.29.md) |
| v0.30 | 2026-12-28 | Forme d'un livre (roman, nouvelles, essai…) : saisie, déduction depuis les fournisseurs, complément sur l'écran 14, filtre de « Mes fiches » (OEU-10, CLA-2, issue #24) | [specifications-v0.30.md](specifications-history/specifications-v0.30.md) |
| v0.31 | 2026-12-29 | Catalogue de la BnF pour les livres (après Open Library, avant Google Books, par ISBN et par titre), « Source : BnF » ; réponses sans résultat gardées 24 heures dans le cache (issue #88) | [specifications-v0.31.md](specifications-history/specifications-v0.31.md) |
| v0.32 | 2026-12-29 | Webapp progressive pour l'iPhone et les navigateurs : sortie du hors-périmètre, dossier `web/` et workflow `web.yml` (§ 1, § 2, [pwa.md](pwa.md), issues #98 et #99) | [specifications-v0.32.md](specifications-history/specifications-v0.32.md) |
| v0.33 | 2026-12-30 | Amis et abonnements : suivre sans confirmation, amitié sur demande acceptée, visibilité *amis* au lieu de *abonnés*, recommandations entre amis (SOC-1, SOC-5, SOC-6 retiré, SOC-10, SOC-11, § 3.7, § 5, écrans 9, 12 et 16, décision 34, issue #15) | [specifications-v0.33.md](specifications-history/specifications-v0.33.md) |
| v0.34 | 2026-12-30 | Partager une œuvre hors de vulubu (messageries, réseaux sociaux) avec un lien public de 30 jours (SOC-12, § 5, décision 35, issues #126 et #128) | [specifications-v0.34.md](specifications-history/specifications-v0.34.md) |
| v0.35 | 2026-12-30 | Partage hors de vulubu : lien WhatsApp dans la webapp sans feuille de partage, vignette du visuel en aperçu de la page publique (SOC-12, décision 35, issue #127) | [specifications-v0.35.md](specifications-history/specifications-v0.35.md) |
| v0.36 | 2026-12-30 | « Mes fiches » : un bouton à deux états par type à la place des onglets, sans « Tout », combinaison gardée sur l'appareil (CLA-1, CLA-2, écran 2, décision 36, issue #96) | [specifications-v0.36.md](specifications-history/specifications-v0.36.md) |
| v0.37 | 2026-12-31 | Amis sur Android : demandes reçues ouvertes par une icône de la barre du haut de mon profil, liste de mes amis ouverte par leur nombre (écran 9, SOC-11, issue #122) | [specifications-v0.37.md](specifications-history/specifications-v0.37.md) |
| v0.38 | 2026-12-31 | Annuler une demande d'ami (`DELETE users/{pseudo}/friend/?cancel=request`) ne retire jamais une amitié acceptée entre-temps (SOC-11, revue de #154) | [specifications-v0.38.md](specifications-history/specifications-v0.38.md) |
| v0.39 | 2026-12-31 | Types d'œuvres de mon vulubu : réglage, carrousel du premier lancement, filtrage (CPT-7, écrans 10 et 17, décision 37, issue #146) | [specifications-v0.39.md](specifications-history/specifications-v0.39.md) |
| v0.40 | 2027-01-01 | Prêt d'un livre à un ami : « Prêter » et « Je l'ai récupéré » sur le détail de la fiche, prêts passés, liste « Livres prêtés » du profil (FIC-8, écrans 5 et 18, `loans` dans `entries/`, décision 38, issue #160) | [specifications-v0.40.md](specifications-history/specifications-v0.40.md) |
| v0.41 | 2027-01-01 | L'emprunteur voit les livres qu'on lui prête : « Prêté par » sur sa fiche, liste « Livres empruntés » du profil avec ajout « à lire » (FIC-8, écrans 5 et 19, `me/borrowed/`, décision 38 modifiée, issue #170) | [specifications-v0.41.md](specifications-history/specifications-v0.41.md) |
| v0.42 | 2027-01-01 | Ordre des types d'œuvres : réglage du profil, appliqué partout où des types sont listés et au type choisi par défaut (CPT-7, écran 10, `work_types_order`, décision 39, issue #166) | [specifications-v0.42.md](specifications-history/specifications-v0.42.md) |
| v0.43 | 2027-01-02 | Prêts et emprunts réunis : un seul bouton « Livres prêtés et empruntés » dans le profil, un seul écran à deux onglets, « Emprunts » puis « Prêts » (FIC-8, écran 18, l'écran 19 devient son onglet « Emprunts ») | version actuelle |
