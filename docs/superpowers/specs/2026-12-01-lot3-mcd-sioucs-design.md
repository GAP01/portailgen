# Lot 3 — Portail généré depuis le MCD NatStar de SIOUCS

Date : 2026-12-01. Branche : `lot3-mcd-sioucs` (partie de `lot2-ergonomie-recherche`, non encore fusionnée).

## Intention

MacifVie a transmis un extrait du modèle de données de l'outil historique SIOUCS (`Doc de travail/MCD_SIOUCS_mini.json`, 14 classes, export du modèle objet NatStar) et une extraction réelle d'un dossier (`Doc de travail/Feuille de calcul sans titre.xlsx`). Le moteur ne sait lire qu'un DDL Oracle ou un schéma PostgreSQL vivant.

But : **montrer à MacifVie, à la prochaine réunion, un portail généré à partir de leur propre modèle** : noms de tables et de colonnes SIOUCS, libellés SIOUCS, liens SIOUCS, sur des données de démonstration crédibles. Le message à faire passer : « vous fournissez le modèle, le portail sort tout seul ».

Scénario de démo visé : taper un nom ou un N° de souscription dans la recherche → fiche de la personne → section « Souscriptions » (directement, sans l'étape intermédiaire CLADRROL) → fiche souscription → émissions → mouvements techniques ; et, depuis la personne, adresses, domiciliations bancaires → mandats, demandes → transactions → opérations.

## Objectifs

1. `analyse --mcd <fichier.json>` : troisième source, exclusive avec `--ddl` et le mode connecté, produisant le même `metamodel.json`.
2. **Raccourcis** déclarés dans `overrides.json` : afficher sur une fiche les objets atteints en passant par une table intermédiaire (cas : PEPERSON → CLADRROL → CESTI).
3. **Indications au générateur** dans `overrides.json` pour que `seed` produise des valeurs crédibles sur des colonnes au nommage SIOUCS (nom, prénom, ville, code postal, montants…) et des dossiers cohérents (chaque personne a au moins une souscription).
4. Un projet client `clients/sioucs/` (overrides, docker-compose, backend, frontend) calqué sur `clients/demo/`, et la démo jouée de bout en bout, captures à l'appui.

## Non-objectifs

- Table des libellés de codes « Zetyp » / listes de valeurs : non fournie ; les codes restent affichés bruts.
- Détection automatique des tables intermédiaires (les raccourcis sont déclarés à la main).
- Classes historisées (`CEHISxxx`) et historique : absentes de l'extrait.
- Mode connecté Oracle, purge RGPD, API de suppression, aperçu au survol, changement de stack (Java contesté en réunion, non tranché).
- Lire les données réelles de l'Excel.

## Anti-objectifs

- Une démo où les écrans exhibent des valeurs absurdes (noms aléatoires illisibles, dates en 2090, montants négatifs) ou des erreurs : pire que pas de démo.
- Un moteur qui devient spécifique à SIOUCS : tout ce qui est propre à SIOUCS va dans `clients/sioucs/overrides.json` ; le lecteur MCD ne connaît que le format NatStar.
- Toute fuite des documents client : ni le JSON ni l'Excel ne sont commités (dossier `Doc de travail/` git-ignoré) ; les tests utilisent un petit MCD synthétique écrit pour l'occasion. Décision de l'utilisateur : les noms de tables et colonnes SIOUCS peuvent être versionnés dans le dépôt privé (overrides, conception, captures sur données fictives), jamais les fichiers sources ni des données réelles.

## Contraintes

Celles de `CLAUDE.md` restent en vigueur (identifiants SQL issus du métamodèle et quotés, valeurs liées, lecture seule, pagination, recherche insensible casse/accents, ≤ 2 s par page et par recherche, textes en français). Les tests existants (160 Java, 50 UI) doivent rester verts ; le portail de démo `clients/demo` doit continuer à fonctionner à l'identique.

## Approches considérées

1. **Lecteur `--mcd` → schéma brut (`RawSchema`) → détection existante** — *retenue*. Le lecteur produit tables, colonnes, clés primaires, clés étrangères et commentaires ; `Detector`, le métamodèle, `seed`, l'API et l'UI ne changent pas pour la lecture. Le moins de code, et un vrai format d'entrée du moteur.
2. Convertisseur MCD → script DDL Oracle, puis `analyse --ddl` : encore moins de code moteur, mais un fichier intermédiaire à gérer et une perte d'information (libellé court et description fusionnés).
3. Constructeur de métamodèle dédié court-circuitant la détection : contrôle total (titres de sections issus des `SETOF`) mais logique doublée pour un gain cosmétique.

Choix de l'utilisateur : 1. Pour la navigation via CLADRROL, choix de l'utilisateur : raccourcis déclarés dans `overrides.json` (plutôt que l'affichage brut de l'étape intermédiaire ou une détection automatique).

## Conception

### 1. Format MCD NatStar (ce que le lecteur doit comprendre)

Objet JSON racine : une entrée par classe (= table). Chaque classe : `descr` (libellé de la classe) et une entrée par attribut, objet avec tout ou partie de :

| Clé | Sens | Traitement |
|---|---|---|
| `descr` | description longue | commentaire de colonne si `text` absent |
| `text` | libellé court (écran NatStar) | commentaire de colonne → libellé métier (priorité sur `descr`) ; `null` ou vide → `descr` |
| `kind: "PRIMARY"`, `variable` | clé primaire (l'entrée n'est pas une colonne ; `variable` nomme la colonne) | clé primaire de la table |
| `inherit` (sur l'entrée PRIMARY) | la classe hérite de la classe nommée | voir héritage |
| `kind: "REFTO"`, `refclass`, `backref?` | colonne clé étrangère vers la clé primaire de `refclass` | colonne + clé étrangère déclarée |
| `kind: "SETOF"`, `refclass`, `backref?` | collection inverse, pas une colonne | ignorée (le lien existe par le `REFTO` d'en face) |
| `memory: "YES"` | attribut calculé, pas une colonne (vérifié : aucun des 92 attributs `memory` n'existe dans l'extraction) | ignoré, même s'il porte `REFTO` |
| (aucune des précédentes) | colonne simple | colonne |

Règles :
- **Types**, déduits du nom de colonne. Algorithme (vérifié sur les 631 colonnes simples du MCD réel : 622 typées, 9 en repli) : retirer le trigramme (3 caractères, plus le `_` s'il suit : `PER_VNOM` → `VNOM`, `STIRCNUMSOC` → `RCNUMSOC`) ; si le reste commence par `R` ou `M` suivi d'une lettre de type, retirer ce `R`/`M` (`RCNUMSOC` → `CNUMSOC`) ; la première lettre donne le type : `V` → STRING, `C` → STRING (code), `D` → DATE, `I` → INTEGER, `F` → DECIMAL, `E` → INTEGER (indicateur/énuméré). Autre lettre (`TRC_AUTO`, `PHY_NSTATUSPER`…) → STRING, avec un seul avertissement récapitulatif listant ces colonnes. Les colonnes `REFTO` sont INTEGER (identifiants `IIDE` numériques). Pas de longueur dans le MCD : STRING sans longueur (le générateur borne lui-même ses valeurs).
- **Clé primaire** : `variable` de l'entrée PRIMARY. Si la classe n'en a pas (cas CEEMI) et qu'elle possède exactement un attribut se terminant par `_IIDE`, celui-ci devient la clé, avec avertissement. Sinon : table sans clé (listée, non ouvrable), avertissement.
- **Héritage** (`inherit: P`, cas PEPHYSIQ hérite de PEPERSON) : la classe fille reçoit comme clé primaire la (les) colonne(s) de clé primaire du parent (ici `PER_IIDE`, conformément à la jointure `pephysiq.per_iide = peperson.per_iide` de l'extraction ; la `variable` `POS_IIDE` est ignorée avec avertissement), et une clé étrangère de cette colonne vers le parent. Le lien étant dans la clé primaire et non nul, la détection existante le classe COMPOSITION.
- **Type des colonnes REFTO** : celui de la clé primaire de la classe cible quand elle est dans le fichier (cas CETRACON, dont la clé `TRC_CCODTRACON` est un code → STRING) ; INTEGER quand la cible est absente — *choix du concepteur*.
- **Nullabilité** (le MCD ne la donne pas) — *choix du concepteur* : NOT NULL pour la clé primaire, pour les REFTO vers une autre classe du fichier (hors auto-références, qui restent nullables pour permettre la génération) ; toutes les autres colonnes sont nullables. Côté `seed`, une colonne qui porte une indication `fake` (§3) ou qui figure dans les `displayColumns`/`searchColumns` n'est jamais laissée vide, pour qu'aucun nom, prénom ou numéro ne manque à l'écran.
- **Cibles absentes** : `refclass` hors du fichier (69 cas dans le MCD mini) → la colonne reste une colonne simple INTEGER, sans lien ; un avertissement **unique par classe cible absente** (pas 50 lignes) listant les colonnes concernées.
- **Nom de la table de la classe** : nom de la classe tel quel (majuscules) ; libellé de table = `descr` de la classe, nettoyé de la parenthèse finale `(Classe historisée)` ou `(Attention …)` — la mention est conservée comme commentaire de table.
- **Encodage** : UTF-8 (vérifié). Les fautes et troncatures du fichier source (« Clé priamire », « Nombre d ») sont reprises telles quelles ; les corriger relève d'`overrides.json`.
- **Robustesse** : JSON invalide, racine non objet → erreur claire, code retour non nul. Attribut non objet, `kind` inconnu → ignoré avec avertissement.

CLI : `analyse --mcd <fichier.json> --overrides … --out …` ; `--mcd`, `--ddl` et le groupe connecté sont mutuellement exclusifs (même mécanisme picocli que `--ddl` / connecté aujourd'hui). Le champ `source` du métamodèle vaut `mcd:<nom du fichier>`.

### 2. Raccourcis (`overrides.json`)

Nouvelle section racine :

```json
"shortcuts": [
  {
    "table": "PEPERSON",
    "via": "CLADRROL",
    "fromColumn": "ADO_R_PER_PROP",
    "toColumn": "ADO_R_STI",
    "label": "Souscriptions",
    "viaColumns": ["ADO_DDATEFFROL", "ADO_DDATFINROL"]
  }
]
```

Sens : sur la fiche d'une ligne de `table`, une section « label » liste les lignes de la table cible du lien `via.toColumn` (ici CESTI) atteintes par les lignes de `via` dont `fromColumn` pointe vers la fiche. `fromColumn` et `toColumn` doivent être des liens détectés de `via` (vers `table` et vers la cible) ; sinon le raccourci est ignoré avec avertissement (comme les autres overrides orphelins).

- **Métamodèle** : `MetaModel` gagne une liste `shortcuts` (`MetaShortcut` : id stable, table, via, fromColumn, toColumn, targetTable, label, viaColumns). Absente du JSON = liste vide (compatibilité des `metamodel.json` existants).
- **Une ligne par ligne de `via`** (une personne liée deux fois à la même souscription sous deux rôles apparaît deux fois, avec ses dates) — *choix du concepteur* : c'est fidèle à la donnée et les `viaColumns` distinguent les lignes. Les colonnes affichées : `viaColumns` (préfixées du libellé de `via` si collision de libellé) puis les colonnes de liste de la cible. Le lien de la ligne ouvre la fiche **cible**.
- **API** : `GET /objets/{table}/{id}/relations` renvoie aussi les raccourcis, avec un `direction` nouveau `SHORTCUT`, `linkId` = id du raccourci, compteur. `GET /objets/{table}/{id}/relations/{linkId}` sert la page (même `TablePage`, pagination et tri par clé de la cible). La requête : jointure `via` ↔ cible sur la clé, filtre `via.fromColumn = ?`, identifiants quotés, valeurs liées. Comptage et page bornés comme les enfants.
- **Section remplacée** : sur la fiche de `table`, la section enfants directe de `via` par `fromColumn` (ici « Adresse rôle ») est masquée quand un raccourci part de `table` par ce même lien — *choix du concepteur* (un écran plus net pour la démo). Les lignes de `via` restent accessibles par la liste de la table et par les fiches des autres parents (pour CLADRROL : adresse, personne-rôle).
- **Les deux sens** — *choix du concepteur* : le scénario part aussi d'un N° de souscription, donc `clients/sioucs` déclare deux raccourcis sur CLADRROL : PEPERSON → « Souscriptions » (`ADO_R_PER_PROP` → `ADO_R_STI`) et CESTI → « Personnes » (`ADO_R_STI` → `ADO_R_PER_PROP`).
- **UI** : `DossierFiche` affiche les raccourcis comme les autres sections (5 lignes + « Voir les N »), placés en tête des sections ; `RelatedView` sert la vue complète. Aucune nouvelle route.

### 3. Indications au générateur

`columns.<C>.fake` dans `overrides.json`, valeurs : `nom`, `prenom`, `ville`, `codePostal`, `adresse`, `telephone`, `email`, `iban`, `montant`, `dateNaissance`, `datePassee`, `code` (avec `fakeValues: ["ARB","STI",…]` optionnel pour un code choisi parmi une liste). Sans indication, comportement actuel. Les règles existantes (tokens `NOM`/`PRENOM`) restent pour la démo actuelle. Le builder peut ajouter des valeurs si un écran de démo l'exige, en les documentant.

Plausibilité attendue sans indication, pour toutes les colonnes : dates entre 1990 et aujourd'hui (naissances 1930–2000 si `fake: dateNaissance`), décimaux positifs à 2 décimales, indicateurs 0/1. `seed` remplit les colonnes REFTO sans cible avec des entiers quelconques.

**Cohérence des dossiers** — *choix du concepteur* : le générateur actuel rattache chaque ligne d'une table fille à un « parent principal » choisi parmi ses liens, et crée les tables sans lien interne (CESTI) comme racines. Sans réglage, CLADRROL pourrait avoir PEADRESS comme parent principal et beaucoup de personnes n'auraient aucune souscription. Ajout dans `overrides.json` d'un réglage par table `seed: { "mainParent": "<colonne lien>", "minPerParent": <n> }` : pour CLADRROL, parent principal `ADO_R_PER_PROP` et au moins 1 ligne par personne, de sorte que **chaque personne ait au moins une souscription**, avec émissions et mouvements derrière (CEEMI et CEMVTTST ont des liens internes qui les rattachent). Les autres liens d'une même ligne (adresse, rôle) restent tirés au hasard parmi les lignes existantes : une adresse-rôle peut pointer vers l'adresse d'une autre personne. C'est accepté pour cette démo, on ne montrera pas ce détail.

Les valeurs de `fakeValues` pour SIOUCS sont choisies par nous (codes plausibles) ; **aucune valeur ne doit être recopiée de l'extraction Excel** (codes utilisateurs, identifiants).

### 4. Projet client `clients/sioucs/`

- `overrides.json` : objet central PEPERSON ; libellés de tables lisibles ; `displayColumns` (PEPERSON : `PER_VNOM`, `PER_VPRN` ; CESTI : `STI_IIDE`…) ; `listColumns` raisonnables pour les tables à 100+ colonnes (CESTI, CEEMI, CEMVTTST) ; `searchColumns` : PEPERSON nom/prénom, CESTI `STI_IIDE` et `STIRCNUMSOC`, les autres tables exclues de la recherche (`[]`) ; badge décès (`PER_DDATDEC`) ; le raccourci Personne → Souscriptions ; indications `fake` ; colonnes techniques masquées si elles encombrent (`*_CIDEUTI`, `*_DDATMAJ`, `*_DDATSAI`…, à juger sur les écrans).
- `docker-compose.yml` (PostgreSQL sur un port distinct, 5434), `backend/` et `frontend/` copiés de la démo (titre « SIOUCS — historique assurance vie »). Le `metamodel.json` généré est git-ignoré. Le chemin du MCD source est passé en ligne de commande (`../../Doc de travail/MCD_SIOUCS_mini.json`) et n'est jamais copié dans `clients/`.
- Volume de démo : 10 000 personnes (`seed --rows 10000`), mêmes exigences de performance que la démo actuelle (≤ 2 s), y compris sur les tables à 200 colonnes.
- Captures d'écran du scénario de démo dans `docs/superpowers/plans/lot3-captures/`, README et CLAUDE.md mis à jour (nouvelle source, raccourcis, `fake`).

### 5. Tests

- Lecteur : MCD synthétique de test (quelques classes inventées couvrant PRIMARY, REFTO interne et externe, SETOF, memory, inherit, classe sans PRIMARY, attribut `text: null`, préfixes de types) ; vérifications sur le `RawSchema` et sur le métamodèle obtenu après détection.
- Test d'acceptation opt-in (ignoré si le fichier est absent, donc jamais en CI) qui lit le vrai `Doc de travail/MCD_SIOUCS_mini.json` : 14 tables, aucune colonne `memory`/`SETOF`, liens attendus (CLADRROL → PEPERSON, PEADRESS, PEPERROL, CESTI ; CEEMI → CESTI ; CEMVTTST → CEEMI ; PEPHYSIQ → PEPERSON…), clé de CEEMI = `EMI_IIDE`, colonnes physiques par table = attributs non `memory` non `SETOF` (comptes de la conception : CEDEM 27+PK… le builder les recalcule).
- Raccourcis : overrides (validation, orphelins), SQL généré, API (relations + page, Testcontainers), UI (section rendue, ligne ouvrant la cible).
- Générateur : chaque `fake` produit une valeur du bon type et plausible.
- Non-régression : suites existantes vertes, démo `clients/demo` inchangée.

## Laissé au builder

Découpage en tâches, noms des classes Java, algorithme exact d'extraction du préfixe de type, ordre des sections, choix des `listColumns`/colonnes masquées SIOUCS au vu des écrans, liste exacte des `fakeValues`.
