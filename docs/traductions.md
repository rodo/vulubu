# Relire et modifier les textes de l'application

Ce guide s'adresse aux personnes qui relisent ou corrigent les textes de vulubu (boutons, titres, messages) **sans être développeur**. Pas besoin d'installer quoi que ce soit : tout se fait depuis le site GitHub.

## Où sont les textes

Tous les textes affichés dans l'application Android sont rangés dans des fichiers `strings.xml`, un par langue. **L'anglais est la langue de référence** ; le français en est la traduction.

| Partie | Anglais (référence) | Français |
|---|---|---|
| Application vulubu | [android/app/src/main/res/values/strings.xml](../android/app/src/main/res/values/strings.xml) | [android/app/src/main/res/values-fr/strings.xml](../android/app/src/main/res/values-fr/strings.xml) |
| Application de modération (admin) | [android/admin/src/main/res/values/strings.xml](../android/admin/src/main/res/values/strings.xml) | [android/admin/src/main/res/values-fr/strings.xml](../android/admin/src/main/res/values-fr/strings.xml) |
| Serveur : e-mails, messages d'erreur, pages web | (dans le code) | [server/locale/fr/LC_MESSAGES/django.po](../server/locale/fr/LC_MESSAGES/django.po) |

Le dossier `values` contient l'anglais, `values-fr` le français. Une autre langue aurait son propre dossier (`values-es` pour l'espagnol, `values-de` pour l'allemand…) : demandez avant d'en créer un.

## À quoi ressemble un texte

```xml
<string name="entries_title">Mes fiches</string>
```

- `entries_title` est le **nom** du texte : c'est lui que le code utilise pour le retrouver. **Ne le modifiez jamais.**
- `Mes fiches` est le **texte affiché** : c'est la seule partie à relire et à corriger.

Le même nom existe dans le fichier anglais et dans le fichier français : pour comprendre où un texte apparaît, comparez les deux.

## Modifier un texte depuis GitHub

1. Ouvrez le fichier avec l'un des liens ci-dessus.
2. Cliquez sur le **crayon** (« Edit this file ») en haut à droite. GitHub peut vous proposer de créer votre propre copie du projet (« fork ») : acceptez.
3. Modifiez le texte entre `>` et `</string>`. Utilisez `Ctrl+F` pour retrouver un mot.
4. Cliquez sur **Commit changes…**, décrivez en une ligne ce que vous avez changé (par exemple « Corrige l'accord de "abonnés" »), choisissez **Create a new branch and start a pull request**, puis validez.
5. Sur la page suivante, cliquez sur **Create pull request**. Votre proposition est envoyée aux mainteneurs, qui la relisent avant de l'intégrer.

Des vérifications automatiques se lancent sur votre proposition. Si l'une d'elles échoue (croix rouge), pas d'inquiétude : un mainteneur vous aidera à corriger.

Regroupez plusieurs corrections dans une même proposition plutôt que d'en faire une par mot.

## Les pièges à connaître

| Ce que vous voulez écrire | Ce qu'il faut taper | Pourquoi |
|---|---|---|
| une apostrophe : `l'œuvre` | `l\'œuvre` | sans la barre oblique `\`, l'application ne se construit plus |
| des guillemets droits : `"` | `\"` | sinon ils disparaissent à l'affichage ; les guillemets français `« »` s'écrivent tels quels |
| le signe `&` | `&amp;` | caractère réservé du format XML |
| le signe `<` | `&lt;` | caractère réservé du format XML |
| un retour à la ligne | `\n` | un vrai retour à la ligne dans le fichier est ignoré |
| des points de suspension | `…` (un seul caractère) | plus propre que trois points `...` |

### Les marqueurs à garder tels quels

Certains textes contiennent des **marqueurs** remplacés par une valeur au moment de l'affichage :

```xml
<string name="about_version">Version %1$s</string>          <!-- devient « Version 0.7.4 » -->
<item quantity="other">%d abonnés</item>                     <!-- devient « 12 abonnés » -->
```

- Gardez **exactement** les marqueurs `%s`, `%d`, `%1$s`, `%2$d`… Vous pouvez les déplacer dans la phrase, mais pas les modifier ni les supprimer.
- Dans le fichier du serveur, les marqueurs ressemblent à `%(pseudo)s` ou `%(count)d` : même règle.

### Les pluriels

Certains textes changent selon le nombre :

```xml
<plurals name="user_followers">
    <item quantity="one">%d abonné</item>
    <item quantity="many">%d abonnés</item>
    <item quantity="other">%d abonnés</item>
</plurals>
```

- `one` sert pour 0 et 1, `other` pour les autres nombres, `many` pour les très grands nombres (« 1 000 000 d'abonnés »).
- Corrigez chaque ligne, mais gardez les trois et ne changez pas les mots `one`, `many` et `other`.

### Autres conseils

- **La place est comptée** sur un téléphone : un bouton doit rester court. Si une traduction est bien plus longue que l'anglais, cherchez une formulation plus brève.
- Ne traduisez pas le nom **vulubu**, ni les noms de services (Google, TMDB, Open Library…).
- Le fichier anglais reste la référence : si vous trouvez une faute en anglais, corrigez-la aussi.
- Ne supprimez pas de ligne et n'en ajoutez pas : chaque nom doit exister dans toutes les langues (c'est la vérification automatique « i18n-strings »).

## Le fichier du serveur (`django.po`)

Il contient les e-mails (vérification d'adresse, mot de passe oublié), les messages d'erreur renvoyés à l'application et les pages web (confidentialité, suppression du compte) :

```po
msgid "Google sign-in is not available right now."
msgstr "La connexion Google n'est pas disponible pour le moment."
```

- `msgid` est le texte anglais d'origine : **ne le modifiez pas**.
- `msgstr` est la traduction : c'est la ligne à corriger. Ici, l'apostrophe s'écrit normalement, sans `\`.
- Une traduction est mise en ligne seulement après une nouvelle livraison du serveur par un mainteneur.

## Une question ?

Ouvrez une [issue](https://github.com/rodo/vulubu/issues/new) en décrivant l'écran et le texte concernés ; une capture d'écran aide beaucoup.
