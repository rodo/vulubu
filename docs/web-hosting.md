# Hébergement de la webapp (PWA)

Comment la webapp de [pwa.md](pwa.md) est publiée, installée et mise à jour sur le serveur de production (issue #100). Toutes les opérations sur le serveur se font **à la main** : il n'y a pas de script de déploiement ni d'accès de GitHub au serveur.

## 1. Principe

- La webapp n'est qu'un ensemble de **fichiers statiques** (HTML, JS, CSS, icônes), servis par nginx. Aucun processus Node en production.
- Elle est servie à la **racine du domaine** du serveur (`SITE_URL`), sur la même origine que l'API (décision 1 de [pwa.md](pwa.md)). Le serveur garde `/api/`, `/admin/`, `/accounts/`, `/static/` et `/media/` ; tout le reste revient à la webapp.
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

```
/home/vulubu/webapp/
├── releases/
│   ├── 0.1.0/          index.html, assets/, …
│   └── 0.2.0/
└── current -> releases/0.2.0
```

Les fichiers appartiennent à l'utilisateur `vulubu` ; nginx (`www-data`) doit seulement pouvoir les **lire** et **traverser** les dossiers jusqu'à eux. Vérifier avec :

```bash
sudo -u www-data namei -l /home/vulubu/webapp/current/index.html
```

Si un dossier bloque (souvent `/home/vulubu` en `750`), au choix :

- `chmod o+x /home/vulubu` : traverser sans pouvoir lister le contenu ;
- ou ajouter `www-data` au groupe `vulubu` (`usermod -aG vulubu www-data`, puis redémarrer nginx), le groupe ayant `x` sur `/home/vulubu` et `r-x` sur `webapp/`.

## 4. Première installation

### 4.1 Dossiers

```bash
sudo -u vulubu mkdir -p /home/vulubu/webapp/releases
```

### 4.2 Configuration nginx

Deux fichiers du dépôt, à copier sur le serveur :

| Dépôt | Serveur | Contenu |
|---|---|---|
| `deploy/nginx/vulubu-webapp.conf` | `/etc/nginx/snippets/vulubu-webapp.conf` | les `location` de la webapp, la compression |
| `deploy/nginx/vulubu-webapp-headers.conf` | `/etc/nginx/snippets/vulubu-webapp-headers.conf` | les en-têtes de sécurité (§ 5) |

Puis, dans le bloc `server { … }` HTTPS de vulubu :

1. **Supprimer tout `location / { proxy_pass … }`** qui envoie aujourd'hui tout le site à gunicorn : il prendrait la place de la webapp.
2. Vérifier que les chemins du serveur ont chacun leur `location` explicite : `/api/`, `/admin/`, `/accounts/` vers gunicorn, `/static/` et `/media/` vers le disque.
3. Ajouter, après ces `location`, `include /etc/nginx/snippets/vulubu-webapp.conf;`.

Forme attendue (à adapter : le bloc existant n'est pas dans le dépôt) :

```nginx
server {
    listen 443 ssl;
    server_name <domaine de SITE_URL>;
    # … certificats, réglages existants …

    location /api/      { proxy_pass http://<gunicorn>; include proxy_params; }
    location /admin/    { proxy_pass http://<gunicorn>; include proxy_params; }
    location /accounts/ { proxy_pass http://<gunicorn>; include proxy_params; }
    location /static/   { alias /<chemin>/staticfiles/; }
    location /media/    { alias /<chemin>/media/; expires max; add_header Cache-Control "public, immutable"; }

    include /etc/nginx/snippets/vulubu-webapp.conf;
}
```

nginx choisit le préfixe le plus long : `/api/…` va à gunicorn même si `location /` existe. Les `location` de la webapp ont leurs propres `add_header` : nginx ignore alors ceux du bloc `server`, d'où le fichier d'en-têtes inclus dans chacune (HSTS compris).

Vérifier que `/etc/nginx/mime.types` connaît `application/wasm` (le décodeur de codes-barres de l'issue #103 en aura besoin) : `grep wasm /etc/nginx/mime.types`, sinon ajouter `application/wasm wasm;`.

```bash
sudo nginx -t && sudo systemctl reload nginx
```

### 4.3 Première version

Suivre le § 6, puis les vérifications du § 8.

## 5. En-têtes de sécurité et CSP

`vulubu-webapp-headers.conf` pose HSTS, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy` (caméra permise à la webapp seule) et la **Content-Security-Policy** :

- `script-src 'self'` : aucun script en ligne ni tiers, sauf celui de la connexion Google (`accounts.google.com/gsi/client`) ; de même pour `style-src`, `frame-src` et `connect-src`.
- `img-src 'self' data: blob: https:` : les couvertures et affiches des **résultats de recherche** viennent directement des fournisseurs (Open Library, redirigé vers archive.org, Google Books, TMDB, OMDb, TVmaze) et les miniatures des vidéos des plateformes. Une liste de domaines casserait à chaque changement chez un fournisseur ; une image ne peut pas exécuter de code.
- La CSP est d'abord en **rapport seul** (`Content-Security-Policy-Report-Only`) : rien n'est bloqué, la console du navigateur signale ce qui le serait. Après quelques jours sans message (console de Safari sur Mac reliée à l'iPhone, ou de Chrome), renommer l'en-tête en `Content-Security-Policy`, puis `nginx -t` et `reload`.
- Avec le scan des codes-barres (issue #103), ajouter `'wasm-unsafe-eval'` à `script-src`.

Vérifié avant la publication : le build de la webapp se charge sans aucune violation avec la CSP **appliquée**, servie par ces fichiers nginx.

## 6. Installer une version

Sur le serveur, en tant que `vulubu` (remplacer `0.1.0`) :

```bash
V=0.1.0
cd /home/vulubu/webapp
curl -fLO "https://github.com/rodo/vulubu/releases/download/web-v$V/vulubu-web-$V.tar.gz"
curl -fLO "https://github.com/rodo/vulubu/releases/download/web-v$V/vulubu-web-$V.tar.gz.sha256"
sha256sum -c "vulubu-web-$V.tar.gz.sha256"          # doit afficher : OK
mkdir "releases/$V"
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
cd /home/vulubu/webapp
ls -v releases                                   # versions disponibles
ln -sfn releases/0.1.0 current.new && mv -T current.new current
```

Garder les 5 dernières versions : lister d'abord celles qui partiraient, puis les supprimer à la main.

```bash
ls -1v releases | head -n -5
```

Rien à sauvegarder : chaque version se reconstruit depuis git et reste téléchargeable dans les releases GitHub.

## 8. Vérifications après installation

Depuis n'importe quel poste (`D` = le domaine de `SITE_URL`) :

```bash
D=https://<domaine>
curl -sI $D/ | grep -iE '^(HTTP|cache-control|content-security|strict-transport)'   # 200, no-cache, CSP, HSTS
curl -sI $D/about | head -1                       # 200 : route de la webapp, servie par index.html
curl -sI $D/assets/<fichier>.js | grep -i cache    # max-age=31536000, immutable
curl -s  $D/api/v1/health/                         # {"status":"ok"} : l'API passe toujours par gunicorn
curl -sI $D/admin/ | head -1                       # 302 vers la connexion de l'admin Django
curl -sI $D/accounts/privacy/ | head -1            # 200 : pages légales du serveur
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
