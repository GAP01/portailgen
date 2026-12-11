# Lot 2 — Ergonomie, esthétique et recherche du portail généré — Conception

Date : 2026-11-27 · Statut : à valider

Légende : **[décidé]** = choisi par le porteur du projet · **[proposition]** = choix de conception fait pendant la rédaction, validé en bloc, corrigeable · **[au constructeur]** = laissé à l'implémenteur.

S'appuie sur la conception générale (`2026-11-17-generateur-portail-historique-design.md`) et sur le lot 1 livré (`main`). Les règles du `CLAUDE.md` restent en vigueur (identifiants SQL issus du métamodèle et quotés, valeurs liées, 404 jamais 500, pagination défaut 20 / max 100, textes en français, aucune écriture dans la base cliente, aucune page > 2 s).

## 1. Intention

Le portail du lot 1 fonctionne mais est **brut** : aucune feuille de style (rendu navigateur par défaut), listes réduites à un libellé par ligne, accueil limité à l'objet central, fiche peu lisible, **aucune recherche**. Or c'est la vitrine du produit, montrée à MacifVie puis à de futurs clients.

Situation d'usage **[décidé]** : le gestionnaire ouvre le portail pour répondre à un notaire ou un bénéficiaire ; il a en main **un nom ou un numéro de contrat**. Il doit retrouver le dossier immédiatement, puis voir tout ce qui le concerne d'un coup d'œil.

## 2. Objectifs, non-objectifs, anti-objectifs

**Objectifs**
- **Recherche** par nom, prénom ou numéro, sur toutes les tables, depuis n'importe quelle page **[décidé]**.
- Portail **agréable et professionnel**, utilisable sans formation.
- Tout reste **généré** depuis le métamodèle : aucun écran spécifique à un client.
- Apparence **personnalisable par client** (couleurs, logo, titre) sans toucher au moteur **[proposition]**.
- Aucune page ni recherche > 2 s sur la démo à 10 000 personnes.

**Non-objectifs** (restent hors lot)
Listes de valeurs, aperçu au survol, chronologie, suppression logique, purge RGPD, journaux, authentification, mode connecté Oracle, mode sombre, mise en page mobile dédiée (le portail vise un poste de travail ≥ 1280 px ; il ne doit simplement pas être cassé en dessous), export.

**Anti-objectifs**
- Créer quoi que ce soit dans la base cliente (index, colonnes, extensions) — même pour accélérer la recherche.
- Introduire une dépendance UI lourde imposée aux projets clients.
- Coder en dur une table ou une colonne de la démo dans le moteur.

## 3. Approches retenues

| Sujet | Options considérées | Choix |
|---|---|---|
| Organisation générale | A « moteur de recherche » seul ; B application avec menu latéral ; **C hybride** | **C [décidé]** : accueil = grande barre de recherche + une tuile par type d'objet ; barre de recherche dans l'en-tête sur toutes les autres pages, pas de menu latéral. |
| Fiche | A fiche + onglets ; B deux colonnes ; **C « dossier »** | **C [décidé]** : bandeau d'identité puis une section empilée par groupe d'objets liés (5 premières lignes + « Voir les N »). |
| Habillage | **CSS maison à variables** ; bibliothèque (MUI, Mantine) ; Tailwind | **CSS maison [décidé]** : aucune dépendance, thème par variables CSS. |
| Moteur de recherche | **SQL généré** ; index séparé (Lucene/OpenSearch) ; plein texte PostgreSQL | **SQL généré [décidé]** : rien n'est créé dans la base ; pour les gros volumes, le moteur produit un script d'index recommandés pour le DBA. Le plein texte PostgreSQL est écarté (il exige d'écrire dans la base). |

Maquettes de référence (fragments HTML, à ouvrir dans un navigateur) : `docs/superpowers/specs/maquettes-lot2/layout.html` (option C) et `fiche.html` (option C).

## 4. Parcours et écrans

Routage par hash (conservé). Routes **[proposition]** :

| Route | Écran |
|---|---|
| `#/` | **Accueil** : titre du portail, grande barre de recherche (focus automatique), grille de tuiles « type d'objet + nombre d'éléments ». L'objet central apparaît en premier. Les tables non ouvrables (sans clé) ont une tuile, leur liste s'affiche mais leurs lignes ne s'ouvrent pas. |
| `#/recherche?q=…` | **Résultats** : groupés par type d'objet (5 par groupe + « Voir les N résultats » qui ouvre la liste filtrée du type), termes trouvés surlignés. |
| `#/t/{table}` (option `?q=`) | **Liste d'un type d'objet** en tableau à colonnes, paginée ; avec `q`, la liste est filtrée par la recherche. |
| `#/o/{table}/{id}` | **Fiche « dossier »**. |
| `#/o/{table}/{id}/r/{linkId}` | **« Voir tout »** d'une section : liste paginée complète des objets liés. |

**En-tête** (toutes les pages sauf l'accueil, qui a sa grande barre) : logo/titre du portail (retour à l'accueil) + champ de recherche. Le fil d'Ariane du lot 1 est conservé sous l'en-tête.

**Ouverture directe** : si une recherche renvoie **un seul résultat au total**, ou une **correspondance exacte unique sur une clé primaire à une seule colonne** (ex. numéro de contrat saisi en entier ; les clés composites ne déclenchent pas d'ouverture directe), la fiche s'ouvre directement au lieu de la page de résultats **[proposition]**. Le bouton Précédent du navigateur ramène à la page d'où l'on venait.

**Fiche « dossier »**
1. **Bandeau** : libellé du type (« Personne »), titre (libellé d'affichage de la ligne), **badge d'état** optionnel (§6), puis les champs sur deux colonnes. Les champs qui sont des liens vers un parent (conjoint, assuré…) sont cliquables, comme au lot 1.
2. **Sections** : une par relation de type enfants (`CHILDREN`) ayant au moins un élément, dans l'ordre des compositions d'abord puis des références, puis par libellé. Chaque section : titre + compteur, tableau des **5 premières lignes** avec les colonnes de liste de la table enfant, lien « Voir les N » si N > 5.
3. Les relations enfants **vides** sont regroupées sur une ligne discrète en fin de page : « Sans élément : Adresses, Journal d'édition ».
4. Les relations **parents** restent exposées par les champs-liens du bandeau ; pas de section dédiée.
5. **Impression** : la fiche s'imprime proprement (en-tête et liens « Voir les N » masqués par `@media print`).

**États** : chargement discret (indicateur n'apparaissant qu'après ~200 ms), liste vide explicite, erreur et 404 lisibles (« Élément introuvable » avec retour à l'accueil), pagination « 1–20 sur 10 000 » avec Précédent / Suivant et numéros de page.

**Accessibilité** : navigation complète au clavier, focus visible, tableaux sémantiques (`<table>`, `<th scope>`), contrastes AA, `aria-current` sur le fil d'Ariane.

## 5. Recherche

**Requête** **[proposition]**
- Saisie de 2 caractères minimum (sinon message d'aide). Découpée en termes sur les espaces.
- Une ligne correspond si **chaque terme** apparaît (contient) dans **au moins une** colonne de recherche de la table. « dupont jean » trouve la ligne NOM=DUPONT, PRÉNOM=Jean.
- Insensible à la casse **et aux accents**, sans extension PostgreSQL : normalisation par `lower(translate(col, 'ÀÂÄÉÈÊËÎÏÔÖÙÛÜÇàâäéèêëîïôöùûüç', 'AAAEEEEIIOOUUUCaaaeeeeiioouuuc'))` appliquée à la colonne et au terme (le terme est normalisé côté Java de la même manière). Les caractères `%`, `_` et `\` du terme sont échappés.
- Colonnes non textuelles de recherche (ex. identifiant numérique) : comparées via `CAST(col AS TEXT)`.
- Les tables sont interrogées **en parallèle** (parallélisme borné, compatible avec la taille du pool de connexions **[au constructeur]**) ; chaque requête a un **délai maximal** (statement timeout ~1,5 s **[au constructeur pour la valeur exacte]**) : un groupe qui dépasse est signalé « recherche incomplète pour ce type » plutôt que de bloquer la page.
- Tri des résultats dans un groupe : correspondances exactes d'abord, puis « commence par », puis le reste ; puis tri stable par clé primaire.

**Colonnes de recherche par défaut** (calculées à l'analyse) **[proposition]**
- Les colonnes de **clé primaire** (numéro de contrat, identifiant) ;
- les colonnes **d'affichage** de type texte (`displayColumns`) ;
- les colonnes texte dont le nom contient `NOM`, `PRENOM`, `NUM`, `REF` ou `LIB` **[au constructeur pour affiner la liste]**.
- Une table sans aucune colonne de recherche n'est pas interrogée.
- `overrides.json` remplace la liste : `tables.<T>.searchColumns: [...]` (liste vide = table exclue de la recherche).

**Index recommandés** : nouvelle commande CLI `index-script --metamodel … --out indexes.sql` qui écrit un script SQL **à remettre au DBA** (jamais exécuté par l'outil) : index sur les colonnes de liens (clés étrangères et conventions `_R_`) et index trigrammes (`pg_trgm`, GIN sur l'expression normalisée ci-dessus) pour les colonnes de recherche, avec un commentaire expliquant chaque index. **[proposition]**

## 6. Métamodèle et `overrides.json`

Ajouts à `MetaTable` **[proposition]** (le `metamodel.json` est régénéré par `analyse`, il n'y a pas de compatibilité à assurer avec l'ancien format) :

| Champ | Rôle | Valeur par défaut calculée à l'analyse |
|---|---|---|
| `listColumns` | colonnes affichées dans les tableaux (listes, sections, résultats) | colonnes d'affichage, puis compléter jusqu'à 5 avec les premières colonnes visibles non techniques (hors colonnes de lien vers un parent déjà représentées, hors clé purement technique numérique si une colonne d'affichage existe) **[au constructeur pour l'heuristique fine]** ; 6 au maximum |
| `searchColumns` | colonnes interrogées par la recherche | §5 |
| `badge` | badge d'état sur la fiche : `{ "column": "DT_DECES", "text": "Décédé le {value}" }` | absent (jamais deviné) |

`overrides.json` accepte les mêmes clés sous `tables.<T>` (`listColumns`, `searchColumns`, `badge`), avec la même règle qu'au lot 1 : prioritaire sur le calcul, conservé à chaque analyse, entrée visant une colonne disparue ignorée avec avertissement, clé inconnue refusée. Le badge s'affiche seulement si la valeur est non nulle ; `{value}` est remplacé par la valeur formatée (date, nombre…).

Pour la démo : `PERSONNE.badge = { "column": "DT_DECES", "text": "Décédé le {value}" }`.

## 7. API (`/api/v1`)

Évolutions, compatibles avec l'existant sauf mention **[proposition]** :

- `GET /objets` : chaque objet ajoute `count` (nombre de lignes). Les comptes sont **mis en cache** pour la durée de vie de l'application (base d'historique quasi figée), calculés au premier appel ; tri : objet central d'abord, puis par libellé.
- `GET /objets/{table}` et `GET /objets/{table}/{id}/relations/{linkId}` : la réponse ajoute `columns: [{name, label, type}]` (les `listColumns` de la table listée) et chaque élément ajoute `values: [...]` alignées sur `columns` (valeurs brutes, formatées côté UI comme les champs de fiche ; les colonnes de lien vers un parent portent aussi `link {table, id}` pour être cliquables). `display` est conservé. `GET /objets/{table}` accepte `q` pour filtrer avec la logique du §5.
- `GET /objets/{table}/{id}` : ajoute `badge` (texte final ou `null`).
- `GET /objets/{table}/{id}/relations` : inchangé (les compteurs servent aux sections).
- **Nouveau** `GET /recherche?q=…&parType=5` : `{ q, groups: [{ table, label, total, incomplete, columns, items }], direct: {table, id} | null }`. `direct` est renseigné dans les cas d'ouverture directe du §4. `q` trop court → 400 avec message.

Les requêtes restent générées par `SqlBuilder` (identifiants quotés issus du métamodèle, valeurs liées).

## 8. Bibliothèque UI (`engine-ui`) et thème

- Une feuille de style **`@portailgen/engine-ui/styles.css`**, importée une fois par le projet client. Classes préfixées `pg-`. Aucune dépendance ajoutée.
- **Thème par variables CSS** déclarées sur `.pg-app` : `--pg-primary` (vert d'eau `#12a594` par défaut), `--pg-header-bg` (bleu nuit `#0f1e3a`), `--pg-bg`, `--pg-surface`, `--pg-text`, `--pg-muted`, `--pg-border`, `--pg-radius`, `--pg-font`. Un client redéfinit ces variables dans sa propre feuille. Style visuel : celui des maquettes et de la présentation (sobre, cartes blanches sur fond gris très clair, typographie système Segoe UI / system-ui).
- `PortailApp` reçoit en plus `title` (défaut « Portail historique ») et `logoUrl` optionnel.
- Nouveaux composants réutilisables exportés : `SearchBox`, `SearchResults`, `DataTable` (tableau + pagination), `DossierFiche` (bandeau + sections). `ObjectList`, `Fiche`, `Relations` du lot 1 peuvent être remplacés ou réécrits ; leur interface publique n'a pas à être conservée (aucun consommateur hors de ce dépôt) **[proposition]**.
- `clients/demo` : importe `styles.css`, déclare `title="Historique assurance vie"`, et un `overrides.json` enrichi (badge, éventuellement `listColumns`).

## 9. Qualité et vérification

- Tests Java (Testcontainers) : normalisation casse/accents, découpage multi-termes, échappement `%`/`_`, ouverture directe, délai dépassé → `incomplete`, `listColumns`/`searchColumns`/`badge` par défaut et via overrides, `index-script`.
- Tests UI (Vitest + Testing Library) : accueil (tuiles, recherche), résultats groupés et surlignage, ouverture directe, fiche dossier (sections, « Voir les N », « Sans élément »), pagination.
- **Vérification visuelle obligatoire** : captures d'écran de chaque écran de la démo (Chrome en mode headless suffit si l'extension navigateur n'est pas disponible), relues avant de déclarer le lot terminé.
- Performance : accueil, résultats, liste, fiche dossier < 2 s sur la démo à 10 000 personnes (mesure consignée).

## 10. Laissé au constructeur

Découpage en composants internes, valeurs exactes de délai et de seuils, heuristique fine des colonnes de liste et de recherche (dans le cadre ci-dessus), détails graphiques dans l'esprit des maquettes, nommage interne.
