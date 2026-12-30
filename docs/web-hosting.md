# Hébergement de la webapp (PWA)

Comment la webapp de [pwa.md](pwa.md) est publiée, installée et mise à jour sur le serveur de production (issue #100). Toutes les opérations sur le serveur se font **à la main**, éventuellement avec le petit script `deploy/deploy-webapp.sh` (§ 6) : GitHub n'a aucun accès au serveur.

## 1. Principe

- La webapp n'est qu'un ensemble de **fichiers statiques** (HTML, JS, CSS, icônes), servis par nginx. Aucun processus Node en production.
- Elle est servie à la **racine du domaine** du serveur (`SITE_URL`), sur la même origine que l'API (décision 1 de [pwa.md](pwa.md)). Le serveur garde `/api/`, `/admin/`, `/accounts/`, `/s/` (Django), `/static/`, `/media/`, `/favicon.ico`, `/robots.txt`, `/sitemap.xml`, `/munin/` et `/android` ; tout le reste revient à la webapp.
- Chaque version est construite par GitHub Actions et publiée comme **release GitHub `web-vX.Y.Z`** (archive `vulubu-web-X.Y.Z.tar.gz` et sa somme `…tar.gz.sha256`). Le dépôt est public : le serveur la télécharge sans jeton.
- Sur le serveur, chaque version a son dossier ; un lien symbolique `current` désigne celle qui est servie. Changer de version, ou revenir en arrière, revient à déplacer ce lien.

## 2. Publier une version (GitHub)

1. Monter la version dans `web/package.json` (`"version": "0.2.0"`) dans la PR qui le justifie.
2. Au merge sur `main`, le workflow **Web app release** (`.github/workflows/web-release.yml`) construit la webapp et crée la release `web-v0.2.0` si ce tag n'existe pas encore. Sans changement de version, il ne publie rien. Il peut aussi être lancé à la main (onglet *Actions*).
3. Les releases web ne sont jamais marquées *latest* : les releases Android (`vX.Y.Z`) restent celles du dépôt.

Variables du dépôt (*Settings → Secrets and variables → Actions → Variables*), lues au build et donc **publiques** :

| Variable | Rôle |
|---|---|
| `VULUBU_GOOGLE_CLIENT_ID` | Client ID OAuth **Web** (déjà défini pour l'app Android, voir [play-store.md](play-store.md)) ; sans lui, pas de bouton Google |
| `VULUBU_WEB_API_BASE_URL` | facultative, à laisser vide : la webapp appelle alors `/api/v1` sur sa propre origine |

## 3. Organisation sur le serveur

Comme les fichiers statiques et les médias de Django (`/home/www-static/vulubu/` et `/home/www-static/vulubu-media/`), la webapp est sous `/home/www-static/`, déjà lisible par nginx :

```
/home/www-static/vulubu-webapp/
├── releases/
│   ├── 0.1.0/          index.html, favicon.svg, assets/
│   └── 0.2.0/
└── current -> releases/0.2.0
```

Une version ne contient que les fichiers de son archive (pour la 0.1.0 : `index.html`, `favicon.svg` et deux fichiers dans `assets/`, dont les noms changent à chaque version) : ni Node, ni configuration, ni secret.

## 4. Première installation

### 4.1 Dossier

Avec l'utilisateur propriétaire de `/home/www-static` :

```bash
mkdir -p /home/www-static/vulubu-webapp/releases
```

### 4.2 Configuration nginx

Le site de production (`/etc/nginx/sites-enabled/vulubu.nginx`) envoie **tout** à gunicorn par `location /`. Le dépôt ne contient pas ce fichier : on le modifie sur le serveur, en gardant tout le reste (certificats, `http2`, taille des envois, délais, `favicon.ico`, `robots.txt`, `sitemap.xml`, `munin`, `android`, `static`, `media`, journaux, redirection du port 80). Trois changements, dans le bloc `server` en `listen 443` :

1. Django ne reçoit plus que **ses routes** : `/api/`, `/admin/`, `/accounts/` et `/s/` (les seules de `server/vulubu/urls.py` ; `/s/` : pages publiques de partage, issue #126), avec `include proxy_params` (mêmes en-têtes qu'avant : `Host`, `X-Real-IP`, `X-Forwarded-For`, `X-Forwarded-Proto`). Le `location /` actuel, qui renvoie à gunicorn, est **supprimé**.
2. `location /` sert la **webapp** depuis `/home/www-static/vulubu-webapp/current`, avec le cache adapté à chaque fichier (`index.html` toujours revalidé, `assets/` gardés un an) et le repli sur `index.html` pour les routes de la webapp.
3. Les types de la webapp sont ajoutés à la compression (`gzip` est déjà actif dans `nginx.conf`).

Compression, à mettre près des autres directives du bloc `server` :

```nginx
    # gzip is on in nginx.conf; add the types of the web app (wasm: barcode decoder, #103).
    gzip_vary on;
    gzip_types text/css application/javascript application/json application/manifest+json image/svg+xml application/wasm;
```

Django, à la place de l'ancien `location /` (garder le `proxy_pass` du fichier actuel s'il diffère) :

```nginx
    # ── Django ───────────────────────────────────────────────────────────
    # Its only routes (server/vulubu/urls.py). Before the web app, everything
    # went to gunicorn through `location /`; now `/` is the web app's.

    location /api/ {
        proxy_pass http://unix:/run/gunicorn-vulubu/gunicorn.sock;
        include proxy_params;
    }

    location /admin/ {
        proxy_pass http://unix:/run/gunicorn-vulubu/gunicorn.sock;
        include proxy_params;
    }

    location /accounts/ {
        proxy_pass http://unix:/run/gunicorn-vulubu/gunicorn.sock;
        include proxy_params;
    }

    # Public share pages (issue #126).
    location /s/ {
        proxy_pass http://unix:/run/gunicorn-vulubu/gunicorn.sock;
        include proxy_params;
    }
```

Webapp, à la suite :

```nginx
    # ── Web app (PWA) ────────────────────────────────────────────────────
    # Files of the current release: /home/www-static/vulubu-webapp/current
    # (a symlink to releases/<version>/, docs/web-hosting.md § 6).
    # Each location includes the security headers: as soon as a location has
    # its own add_header, nginx drops those of the server block.

    # Entry points: always revalidated, otherwise users stay on an old version.
    location = /index.html {
        root /home/www-static/vulubu-webapp/current;
        include /etc/nginx/snippets/vulubu-webapp-headers.conf;
        add_header Cache-Control "no-cache" always;
    }

    location = /sw.js {
        root /home/www-static/vulubu-webapp/current;
        include /etc/nginx/snippets/vulubu-webapp-headers.conf;
        add_header Cache-Control "no-cache" always;
    }

    location = /manifest.webmanifest {
        root /home/www-static/vulubu-webapp/current;
        types { }
        default_type application/manifest+json;
        include /etc/nginx/snippets/vulubu-webapp-headers.conf;
        add_header Cache-Control "no-cache" always;
    }

    # Fingerprinted files (name = content hash): cached for a year.
    # No "always": an error (404 during a deployment) must not be cached for a year.
    location /assets/ {
        root /home/www-static/vulubu-webapp/current;
        include /etc/nginx/snippets/vulubu-webapp-headers.conf;
        add_header Cache-Control "public, max-age=31536000, immutable";
        try_files $uri =404;
    }

    # Everything else: files at the root (icons…), else index.html, so that the
    # web app's own routes (/about, /entries/…) survive a reload.
    location / {
        root /home/www-static/vulubu-webapp/current;
        include /etc/nginx/snippets/vulubu-webapp-headers.conf;
        add_header Cache-Control "public, max-age=86400";
        try_files $uri /index.html;
    }
```

Le fragment `deploy/nginx/vulubu-webapp-headers.conf` s'installe dans `/etc/nginx/snippets/vulubu-webapp-headers.conf` (en-têtes de sécurité, § 5).

**Installer la webapp (§ 6) avant de changer nginx** : sinon `/` renverrait une erreur tant que `current` n'existe pas. Puis :

```bash
sudo cp /etc/nginx/sites-enabled/vulubu.nginx /root/vulubu.nginx.avant-webapp   # pour revenir en arrière
sudo cp vulubu-webapp-headers.conf /etc/nginx/snippets/
sudoedit /etc/nginx/sites-enabled/vulubu.nginx                                  # les trois changements ci-dessus
sudo nginx -t && sudo systemctl reload nginx
```

Pour revenir à l'état d'avant : recopier `/root/vulubu.nginx.avant-webapp`, `nginx -t`, `reload`.

`/etc/nginx/mime.types` du serveur connaît déjà `application/wasm` (décodeur de codes-barres de l'issue #103).

### 4.3 Première version

Installer la première version (§ 6, avant la configuration nginx) : `deploy-webapp.sh 0.1.0`. Puis les vérifications du § 8.

## 5. En-têtes de sécurité et CSP

`vulubu-webapp-headers.conf` pose HSTS, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy` (caméra permise à la webapp seule) et la **Content-Security-Policy** :

- `script-src 'self'` : aucun script en ligne ni tiers, sauf celui de la connexion Google (`accounts.google.com/gsi/client`) ; de même pour `style-src`, `frame-src` et `connect-src`.
- `img-src 'self' data: blob: https:` : les couvertures et affiches des **résultats de recherche** viennent directement des fournisseurs (Open Library, redirigé vers archive.org, Google Books, TMDB, OMDb, TVmaze) et les miniatures des vidéos des plateformes. Une liste de domaines casserait à chaque changement chez un fournisseur ; une image ne peut pas exécuter de code.
- La CSP est d'abord en **rapport seul** (`Content-Security-Policy-Report-Only`) : rien n'est bloqué, la console du navigateur signale ce qui le serait. Après quelques jours sans message (console de Safari sur Mac reliée à l'iPhone, ou de Chrome), renommer l'en-tête en `Content-Security-Policy`, puis `nginx -t` et `reload`.
- `script-src` contient `'wasm-unsafe-eval'` : le décodeur des codes-barres (issue #103) est en WebAssembly. Son fichier `.wasm` est servi par la webapp elle-même (`/assets/`), jamais par un CDN. **Recopier `vulubu-webapp-headers.conf` sur le serveur** (`/etc/nginx/snippets/`), puis `nginx -t` et `reload`, avant d'appliquer la CSP.

Vérifié avant la publication : le build de la webapp se charge sans aucune violation avec la CSP **appliquée**, servi par ce site nginx.

## 6. Installer une version

Sur le serveur, avec l'utilisateur propriétaire de `/home/www-static`.

### 6.1 Avec le script

`deploy/deploy-webapp.sh` (à copier une fois sur le serveur, par exemple dans `/home/www-static/bin/`) fait exactement les commandes du § 6.2 :

```bash
deploy-webapp.sh 0.2.0
```

- Il télécharge l'archive et sa somme, vérifie la somme, décompresse dans `releases/0.2.0/` (en refusant une archive sans `index.html`), rend les fichiers lisibles par nginx, puis bascule `current`.
- Une version déjà présente n'est pas retéléchargée : le script ne fait que basculer `current`. C'est aussi la commande pour **revenir en arrière** (§ 7).
- Il s'arrête à la première erreur (release absente, somme fausse) sans toucher à `current`.
- Variables facultatives : `VULUBU_WEBAPP_ROOT` (défaut `/home/www-static/vulubu-webapp`), `VULUBU_REPOSITORY` (défaut `rodo/vulubu`).

### 6.2 À la main

Les mêmes étapes, commande par commande (remplacer `0.1.0`) :

```bash
V=0.1.0
cd /home/www-static/vulubu-webapp
curl -fLO "https://github.com/rodo/vulubu/releases/download/web-v$V/vulubu-web-$V.tar.gz"
curl -fLO "https://github.com/rodo/vulubu/releases/download/web-v$V/vulubu-web-$V.tar.gz.sha256"
sha256sum -c "vulubu-web-$V.tar.gz.sha256"          # doit afficher : OK
mkdir -p "releases/$V"
tar -xzf "vulubu-web-$V.tar.gz" -C "releases/$V"
ln -sfn "releases/$V" current.new && mv -T current.new current   # bascule atomique
rm "vulubu-web-$V.tar.gz" "vulubu-web-$V.tar.gz.sha256"
```

- Pas besoin de recharger nginx : il suit le lien à chaque requête.
- La bascule par `mv -T` est atomique : aucune requête ne voit un dossier à moitié copié.
- Les utilisateurs déjà sur la page reçoivent les nouveaux fichiers au prochain chargement (`index.html` n'est jamais mis en cache) ; avec le service worker (issue #106), un message proposera de recharger.

## 7. Revenir en arrière, faire le ménage

Revenir à la version précédente :

```bash
ls -v /home/www-static/vulubu-webapp/releases    # versions disponibles
deploy-webapp.sh 0.1.0                           # déjà présente : seul `current` bascule
```

ou, sans le script :

```bash
cd /home/www-static/vulubu-webapp
ln -sfn releases/0.1.0 current.new && mv -T current.new current
```

Garder les 5 dernières versions : lister d'abord celles qui partiraient, puis les supprimer à la main.

```bash
ls -1v releases | head -n -5
```

Rien à sauvegarder : chaque version se reconstruit depuis git et reste téléchargeable dans les releases GitHub.

## 8. Vérifications après installation

Depuis n'importe quel poste (`D` = `SITE_URL`) :

```bash
D=https://vulubu.quiedeville.org
curl -sI $D/ | grep -iE '^(HTTP|cache-control|content-security|strict-transport)'   # 200, no-cache, CSP, HSTS
curl -sI $D/about | head -1                       # 200 : route de la webapp, servie par index.html
curl -sI $D/assets/<fichier>.js | grep -i cache    # max-age=31536000, immutable
curl -s  $D/api/v1/health/                         # {"status":"ok"} : l'API passe toujours par gunicorn
curl -sI $D/admin/ | head -1                       # 302 vers la connexion de l'admin Django
curl -sI $D/accounts/privacy/ | head -1            # 200 : pages légales du serveur
curl -sI $D/s/AAAAAAAA/ | head -1                  # 404 du serveur (page de partage), pas la webapp
curl -sI $D/static/admin/css/base.css | head -1    # 200 : statiques de l'admin Django
curl -sI $D/android | grep -i location             # Play Store
curl -sI http://vulubu.quiedeville.org/ | head -1  # 301 vers https
```

Et à la main :

- l'admin Django, un lien de vérification d'e-mail et un lien de mot de passe oublié (`/accounts/…`) s'ouvrent toujours ;
- un visuel (`/media/…`) s'affiche dans l'app Android ;
- « À propos » de la webapp affiche la version et le commit attendus.

## 9. Connexion Google

Dans la console Google Cloud, **API et services → Identifiants**, ouvrir le client OAuth **Web** (celui de `GOOGLE_OAUTH_CLIENT_ID`) et ajouter le domaine de `SITE_URL` (`https://…`, sans chemin) aux **Origines JavaScript autorisées**. Pour le développement, ajouter aussi `http://localhost:5173`. Rien à changer côté serveur : il vérifie déjà ce Client ID comme audience (décision 21 des spécifications). La prise en compte par Google peut prendre quelques minutes.

## 10. Côté Django

Rien à changer : même origine, donc `ALLOWED_HOSTS`, `SITE_URL` et CORS restent tels quels. Les limites de débit ne changent pas non plus (la webapp appelle les mêmes routes).

## 11. Supervision

Ajouter à la supervision existante une requête sur `/` (200, `text/html`) à côté de celle de `/api/v1/health/` : elle détecte un lien `current` cassé ou des droits de lecture perdus.

## 12. Recette sur iPhone

À faire après la première installation, puis à chaque version importante :

1. Ouvrir le domaine dans Safari : la page s'affiche, « Serveur : joignable ».
2. *Partager → Sur l'écran d'accueil* ; ouvrir l'icône : plein écran, sans barre de Safari.
3. Installer une nouvelle version (§ 6) et vérifier que la webapp la prend (« À propos »).
4. Plus tard, avec les issues suivantes : connexion e-mail et Google (#101), scan d'un code-barres (#103, demande HTTPS), lecture hors ligne et message de mise à jour (#106).
