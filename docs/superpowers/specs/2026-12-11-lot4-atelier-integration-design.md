# Lot 4 — Atelier d'intégration : générer et paramétrer un portail sans ligne de commande

Date : 2026-12-11. Branche de départ : `lot3-mcd-sioucs` (contient `clients/sioucs` et `analyse --mcd`).

## Intention

Aujourd'hui, monter le portail d'un client demande d'enchaîner à la main des commandes `portail-cli.jar` (`analyse`, `seed`), d'éditer `overrides.json` dans un éditeur de texte, puis de relancer le backend pour voir le résultat. C'est réservé à un développeur et c'est lent.

But : un **atelier** à l'usage de l'**intégrateur** qui monte le portail d'un nouveau client. Il y choisit la source du modèle, lance l'analyse et la génération des données de démonstration, puis **corrige le paramétrage en naviguant dans le portail lui-même** et voit chaque correction immédiatement. S'il est prêt à temps, l'atelier sert aussi de démo devant MacifVie (« vous fournissez le modèle, le portail sort tout seul, et on l'ajuste en quelques clics »).

**Réunion du 11 décembre avec MacifVie** (Benoît, Philippe, Brice) : le premier portail généré depuis le MCD est jugé « base technique » ; il lui faut une **interface d'administration distincte du portail final**, destinée au **business analyst**, pour choisir les entités primaires servant de points d'entrée (Personne et Contrat), les champs affichés et leurs libellés, plutôt que de réécrire le portail. Le parcours principal est : rechercher une personne ou un N° de contrat → fiche synthétique (souscriptions, adresses, coordonnées bancaires…) ; naviguer par des tables techniques comme Adresse n'est pas le parcours principal, et le premier écran ne doit pas lister toutes les tables. **Échéance : POC plus propre pour le 15 décembre** (présentation à Nicolas), centré Personne / Contrat, libellés améliorés (Brice fournit des libellés corrigés), scénario de navigation démontrable.

« Contrat » dans le vocabulaire de la réunion désigne la table **CESTI** (Souscription) : les points d'entrée visés pour la démo sont donc PEPERSON et CESTI (confirmé par l'utilisateur).

L'atelier est donc utilisé par deux profils : l'intégrateur (source, analyse, données de démo) et le business analyst (points d'entrée, libellés, champs affichés). Pour le lot 4, un seul atelier sert les deux, sans gestion de rôles. **[appel de l'assistant]** C'est un **outil local**, lancé sur le poste de l'intégrateur qui a le dépôt cloné ; le business analyst l'utilise à ses côtés ou en démo. Il n'est pas déployé sur Railway (seul le portail l'est) et ne fait pas partie du code remis à MacifVie au lot 4. « Choisir les champs affichés » se limite ici à afficher/masquer un champ (formulation de l'utilisateur) ; la composition de la fiche synthétique (sections, ordre) reste à un lot suivant.

La conception initiale (`2026-11-17-generateur-portail-historique-design.md`) avait repoussé l'écran d'administration à « une étape produit ultérieure » ; décision de l'utilisateur : être ambitieux dès maintenant, l'atelier doit permettre de corriger le paramétrage, pas seulement lancer la génération.

## Objectifs

1. **Console** : pour un projet client existant (`clients/<nom>/`), choisir la source (DDL Oracle, MCD NatStar, base PostgreSQL), lancer l'analyse et en voir le bilan (tables, colonnes, liens, avertissements) ; générer les données de démonstration ; ouvrir le portail en mode édition.
2. **Mode édition dans le portail**, avec résultat immédiat :
   - **points d'entrée** : choisir les tables qui apparaissent en tuiles sur l'accueil et dans lesquelles la recherche cherche ; il est inutile d'en avoir un par table ;
   - **libellé d'un champ** : le renommer sur place ;
   - **affiché / masqué** : masquer ou réafficher un champ.
3. Toute correction est enregistrée dans `clients/<nom>/overrides.json` et le `metamodel.json` du projet est réécrit : le backend client, relancé, sert exactement ce que l'intégrateur a vu.
4. Nouveau réglage moteur **points d'entrée** (`entryPoints`), respecté par le portail livré.
5. **Import de libellés en masse** : Brice fournira probablement ses libellés corrigés dans un tableur. La console accepte un fichier CSV (export du tableur, séparateur `;` ou `,`, UTF-8) de colonnes `table`, `colonne`, `libellé` (`colonne` vide = libellé de la table) ; l'atelier affiche un aperçu (lignes reconnues, tables/colonnes inconnues ignorées, libellés qui changent) puis applique tout en une seule écriture d'`overrides.json`. [appel de l'assistant : CSV plutôt que `.xlsx`, pour rester simple ; tout tableur sait l'exporter]

6. **Transcodage minimal** (demandé en réunion, ajouté au lot 4 par décision de l'utilisateur) : pour une colonne, une liste de correspondances code → libellé métier, dans `overrides.json` : `columns.<C>.codes: {"FV1": "Famille vie individuelle", "0": "Non", "1": "Oui"}`. Le portail affiche le libellé partout où la valeur apparaît (fiche, tableaux, résultats de recherche), avec le code brut en infobulle ; un code absent de la liste reste affiché brut (accepté pour le POC). La recherche ne porte pas sur les libellés de codes [appel de l'assistant]. Dans l'atelier : sur la fiche, un bouton « Codes » à côté du champ ouvre la liste des valeurs distinctes présentes en base pour cette colonne (les 200 plus fréquentes) avec un libellé à saisir pour chacune ; l'import CSV accepte aussi des lignes `table ; colonne ; code ; libellé`. `seed` tire les valeurs de démo dans les codes déclarés si la colonne n'a pas de `fakeValues` [appel de l'assistant, pour que la démo montre des libellés].
7. **Retouches de navigation** (demandées en réunion, ajoutées au lot 4) :
   - **Champ d'ouverture d'une ligne** : aujourd'hui seule la première colonne d'un tableau ouvre la fiche. Désormais ce sont les colonnes d'affichage de la table (`displayColumns`, ex. nom et prénom pour Personne, N° pour Souscription), et toute colonne de lien reste cliquable vers sa cible. Réglable dans l'atelier : en mode édition, une icône sur l'en-tête de colonne la marque « ouvre la fiche » (écrit dans `displayColumns`).
   - **Parcours Personne → Contrat/Souscription → historiques** : les raccourcis existants (Personne ↔ Souscription via CLADRROL) sont placés en tête de la fiche ; le numéro de souscription est le titre de sa fiche et le libellé du lien qui y mène. Les autres irritants relevés par Brice et Philippe lors de leurs tests seront traités comme corrections de paramétrage dans l'atelier, ou en issues séparées s'ils demandent du code.

**Livrable du 15 décembre** (décision de l'utilisateur) : l'atelier complet, le transcodage minimal et les retouches de navigation. Ordre de construction pour que la démo soit jouable au plus tôt même si la fin manque : (1) `entryPoints` dans le moteur et l'accueil, (2) retouches de navigation, (3) transcodage dans le moteur et le portail, (4) métamodèle remplaçable à chaud + corrections dans l'atelier, (5) mode édition (épingles, crayons, yeux, codes), (6) import CSV des libellés et des codes, (7) console source/analyse, (8) génération des données depuis la console.

## Non-objectifs

- Créer un projet client de zéro (dossier, backend, frontend, ports) : l'intégrateur part d'un projet existant (décision de l'utilisateur).
- Éditer dans l'atelier les autres réglages d'`overrides.json` (liens, raccourcis, badge, colonnes de liste et de recherche, indications `fake`/`seed`, objet central) : ils restent éditables dans le fichier et sont préservés tels quels.
- Authentification, gestion multi-utilisateurs, édition simultanée.
- Démarrer Docker ou la base : l'atelier suppose la base joignable et le dit clairement sinon.
- Mode connecté Oracle (toujours hors périmètre).
- **Rattacher une colonne à une table de référence de la base** (transcodage par jointure) : lot suivant ; le lot 4 ne fait que le transcodage par liste saisie (objectif 6), suffisant pour la démo puisque les tables « Zetyp » ne sont pas dans l'extrait SIOUCS.
- Détection automatique des énumérations : lot suivant.
- Activation des liens et mode d'ouverture des informations liées (évoqués en réunion) : lot suivant.
- Purge : procédure séparée, jamais générée ni configurée depuis le portail ou l'atelier (décision de réunion).
- Déploiement du prototype sur Railway avec authentification basique : tâche distincte, ne dépend pas de l'atelier.

## Anti-objectifs

- **Un portail livré capable d'écrire** : le backend client (`engine-api`) reste strictement en lecture ; aucun code d'édition n'y est livré, ni activable par option. Le mode édition n'existe que dans l'atelier.
- Une correction qui disparaît : une ré-analyse n'écrase jamais `overrides.json` ; une correction enregistrée par l'atelier ne perd aucune autre entrée du fichier (`fake`, `fakeValues`, `seed`, raccourcis…).
- Une démo qui fige ou attend : chaque correction s'affiche en moins d'une seconde, sans redémarrage.
- L'atelier qui écrit dans la base cliente : seule la génération des données de démonstration écrit, sur une base de démo, avec les garde-fous de `seed` (table repère `portailgen_demo`, `--force` explicite).

## Contraintes

Celles de `CLAUDE.md` restent en vigueur (identifiants SQL issus du métamodèle et quotés, valeurs liées, pagination, ≤ 2 s par page, textes en français, stack Java 21 / Spring Boot / PostgreSQL / React 19). Les tests existants restent verts ; `clients/demo` et `clients/sioucs` continuent de fonctionner à l'identique tant qu'aucun `entryPoints` n'est déclaré.

## Approches considérées

| | Approche | Pour | Contre |
|---|---|---|---|
| **A** | **Atelier séparé qui embarque le moteur** : nouveau serveur Spring Boot qui appelle `engine-core` en direct (analyse, fusion des overrides, seed), sert le portail du client avec un métamodèle remplaçable à chaud, et une interface React qui réutilise `engine-ui` en mode éditable | Correction visible immédiatement ; portail livré inchangé et en lecture seule ; aucun processus externe à piloter | Un module de plus à construire |
| B | Atelier qui pilote la CLI et redémarre le backend client après chaque correction | Peu de code nouveau | 10 à 20 s par correction, pilotage de processus fragile sous Windows, pénible en démo |
| C | Points d'écriture ajoutés à `engine-api`, activés par une option | Le moins de travail | Le portail livré à MacifVie contiendrait du code d'écriture sur disque : contraire à la règle de lecture seule |

**Retenue : A** (choix de l'utilisateur), seule à donner un résultat immédiat tout en gardant le portail livré en lecture seule.

## Conception

### Vue d'ensemble

```
                 ┌──────────────── engine-atelier (Spring Boot) ────────────────┐
  intégrateur ──►│ /atelier/api : projet, source, analyse, seed, corrections    │──► clients/<nom>/overrides.json
  (navigateur)   │ /api/v1      : API du portail (engine-api), métamodèle à chaud│──► clients/<nom>/metamodel.json
                 │  RawSchema détecté en mémoire + overrides → fusion → modèle   │
                 └──────────────────────────────┬───────────────────────────────┘
                                                ▼ lecture (+ écriture seed uniquement)
                                      base de démo du client (PostgreSQL)
```

### 1. Réglage moteur « points d'entrée » (`engine-core`, `engine-api`, `engine-ui`)

- `overrides.json`, à la racine : `"entryPoints": ["PEPERSON", "CESTI", "CEDEM"]` (noms de tables, dans l'ordre d'affichage). Absent ou `null` : comportement actuel (toutes les tables sont des points d'entrée). Liste vide `[]` : refusée avec avertissement et traitée comme absente (un portail sans aucune entrée n'a pas de sens). Les noms de tables disparues sont ignorés avec avertissement, comme les autres overrides.
- Le métamodèle porte la liste résolue (`MetaModel.entryPoints`, vide = toutes les tables) pour que le backend client n'ait pas besoin d'`overrides.json`.
- `GET /api/v1/objets` expose pour chaque table un booléen `entryPoint`. L'accueil (`Home`) n'affiche en tuiles que les points d'entrée, dans l'ordre de la liste (objet central en premier si aucun ordre n'est donné).
- La recherche globale (`GET /recherche`) ne cherche que dans les points d'entrée qui ont des colonnes de recherche (`searchColumns` non vide). La recherche filtrée d'une liste (`/objets/{t}?q=`) reste possible sur toute table.
- Les autres tables restent accessibles par navigation (fiches, sections liées, fil d'Ariane, URL directe).

### 2. Métamodèle remplaçable à chaud (`engine-api`, sans écriture)

Aujourd'hui `MetaModel` est un bean figé injecté dans `RowRepository`, `TablePages`, `SearchService` et `ObjetsController`. On introduit une source de métamodèle (`MetaModelSource`, un simple fournisseur du modèle courant) lue à chaque requête par ces classes. Le backend client utilise une source fixe chargée depuis `portail.metamodel` (comportement inchangé) ; l'atelier fournit une source dont il remplace le modèle après chaque correction (remplacement atomique : une requête en cours garde le modèle avec lequel elle a commencé). Aucun point d'écriture n'est ajouté à `engine-api`.

### 3. Module `engine/engine-atelier` (Spring Boot, Java)

- Embarque `engine-core` et `engine-api` ; sert sous `/api/v1` le portail du projet ouvert et sous `/atelier/api` les fonctions de l'atelier. Port par défaut 8090 [appel de l'assistant].
- **Projet ouvert** : un seul à la fois, désigné au lancement (`--projet clients/sioucs`) ou choisi dans la console parmi les dossiers de `clients/`. L'atelier lit la connexion à la base dans `clients/<nom>/backend/src/main/resources/application.yml` (`spring.datasource.*`, `portail.schema`) ; changer de projet recrée la connexion.
- **Mémoire de la source** : `clients/<nom>/atelier.json` (versionné) retient la nature et l'emplacement de la source (`{"source": {"type": "mcd", "path": "Doc de travail/MCD_SIOUCS_mini.json"}}` ; pour une base : URL JDBC, utilisateur et schéma, **jamais le mot de passe**, redemandé à chaque analyse). Au démarrage, si `atelier.json` existe et que la source est lisible, l'atelier ré-analyse automatiquement ; sinon il charge le `metamodel.json` existant et invite à relancer l'analyse.
- **Analyse** : appelle `OracleDdlReader` / `McdReader` / `PostgresIntrospector`, puis `Detector`, garde le `RawSchema` détecté en mémoire, fusionne avec `overrides.json` (`OverridesMerger`), écrit `metamodel.json`, remplace le modèle servi. Le bilan (nombre de tables, colonnes, liens, table centrale, avertissements) est rendu à la console.
- **Correction** : `PUT /atelier/api/corrections` avec une correction unitaire (`entryPoint {table, actif, position}`, `columnLabel {table, column, label|null}`, `columnHidden {table, column, hidden}`, `tableLabel {table, label|null}`, `columnCodes {table, column, codes}`, `openColumns {table, columns}`). Les valeurs distinctes d'une colonne pour l'édition des codes sont lues par l'atelier (`GET /atelier/api/tables/{t}/colonnes/{c}/valeurs`, requête générée, identifiants quotés, limitée à 200). L'atelier relit `overrides.json`, applique la correction, le réécrit, refusionne avec le schéma détecté en mémoire, réécrit `metamodel.json`, remplace le modèle servi, et renvoie les avertissements éventuels. `label: null` supprime la correction (retour au libellé détecté).
- **Écriture d'`overrides.json`** : lecture puis réécriture via le record `Overrides` (qui couvre tout le format, la lecture échoue déjà sur toute clé inconnue), JSON indenté sur 2 espaces, ordre des clés conservé. Écriture dans un fichier temporaire puis remplacement, pour ne jamais laisser un fichier à moitié écrit. Une entrée devenue vide (colonne sans libellé ni `hidden`, ni `fake`) est retirée. La mise en forme manuelle d'origine (tableaux sur une ligne) peut être perdue : accepté.
- **Génération des données** : reprend la logique de `seed` (`DemoSchemaWriter`, `FakeDataGenerator`) en tâche de fond, avec progression affichée ; nombre de lignes et graine saisis dans la console. Si la base n'a pas été créée par un `seed` précédent, l'atelier affiche le refus et propose « Écraser quand même » avec une confirmation explicite (équivalent de `--force`).
- **Vue d'édition des colonnes** : `GET /atelier/api/tables/{t}` renvoie toutes les colonnes de la table, y compris masquées, avec libellé courant, libellé détecté et état masqué, pour que le mode édition puisse afficher les champs masqués et les réafficher.

### 4. Interface de l'atelier (`engine/engine-atelier-ui`, React 19, workspace npm)

- **Console** (`#/atelier`) : trois blocs, voir maquette `atelier-parcours.html` (visual companion) :
  1. *Source* : type (DDL / MCD / base), chemin ou paramètres de connexion, bouton « Analyser », bilan et avertissements ;
  2. *Données de démonstration* : base (lue dans le projet), nombre de personnes, bouton « Générer les données », progression ; facultatif ;
  3. *Portail* : bouton « Ouvrir le portail en mode édition ».
- **Mode édition** : le portail du client (`PortailApp` d'`engine-ui`) avec un bandeau « Mode édition : vos corrections sont enregistrées dans overrides.json — [Retour à la console] ».
  - *Accueil* : les points d'entrée en tuiles, chacune avec une épingle pour la retirer ; en dessous, en grisé et seulement en mode édition, les autres tables avec une épingle pour les ajouter ; ordre réglable par glisser-déposer ou flèches [appel du constructeur]. Un crayon sur une tuile renomme la table.
  - *Fiche* (et en-têtes de colonnes des tableaux) : un crayon à côté de chaque libellé de champ pour le renommer sur place (Entrée valide, Échap annule, champ vidé = retour au libellé détecté) ; un œil pour masquer ou réafficher le champ. Les champs masqués restent visibles en grisé en mode édition seulement, **avec leur libellé mais sans leur valeur** [appel de l'assistant] : l'API du portail ne renvoie jamais les colonnes masquées et n'est pas modifiée pour l'atelier ; la liste des champs masqués vient de `GET /atelier/api/tables/{t}`. Masquer agit partout : fiche, tableaux, recherche.
  - Après chaque correction, l'écran se rafraîchit avec le nouveau modèle.
- `engine-ui` gagne une option d'édition, absente par défaut : `PortailApp` accepte une prop facultative `edition` (fonctions de correction fournies par l'atelier). Sans elle, aucun crayon, œil ni épingle n'est rendu ; les frontends clients ne la passent pas et sont inchangés.

### 5. Tests

- `engine-core` : fusion des `entryPoints` (absent, liste, table disparue, liste vide) ; aller-retour lecture/écriture d'`overrides.json` sans perte sur les fichiers de `clients/demo` et `clients/sioucs` ; application de chaque correction unitaire.
- `engine-api` : `entryPoint` dans `/objets`, recherche limitée aux points d'entrée, remplacement du modèle à chaud.
- `engine-atelier` : tests d'intégration (Testcontainers) analyse → correction → API du portail reflète la correction, `overrides.json` et `metamodel.json` réécrits ; refus de seed sur base étrangère.
- UI (Vitest) : accueil filtré par points d'entrée ; en mode édition, épingle, crayon, œil appellent la bonne correction ; sans `edition`, aucun contrôle d'édition.
- Démo jouée de bout en bout sur `clients/sioucs` : réduire l'accueil à Personne, Souscription, Demande ; renommer un champ ; masquer un champ ; relancer le backend client et constater le même résultat sur le port 5174.

## Laissé au constructeur

Découpage exact des classes et des endpoints, format précis des corrections, ports de l'atelier, outil de glisser-déposer, gestion de la progression du seed, présentation détaillée (dans le thème `--pg-*` existant), messages d'erreur.
