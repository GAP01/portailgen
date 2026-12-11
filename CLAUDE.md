# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Contexte

POC d'un **portail trentenaire** : un portail web pour gestionnaire qui affiche **toutes** les données d'une base historique, via un **moteur d'IHM générique piloté par le modèle de données** (pas d'écrans codés à la main). Le code sera remis à MacifVie. Stack imposée : Java 21 / Spring Boot / PostgreSQL / React 19.

Documents de cadrage (font foi pour le besoin) : `Appel d'offre.docx` (périmètre, performance, livrables) et `Portail trentenaire.docx` (ESF FEV1889 ; seule la section *Solutions détaillées* est renseignée). `Doc de travail/` (git-ignoré, confidentiel) : MCD SIOUCS réel, extraction Excel réelle, transcriptions — à lire seulement, jamais à copier dans le dépôt (ni test, ni fixture, ni valeur de `fakeValues`). Le plan et les rapports de tâches sont dans `.superpowers/sdd/` (git-ignoré) et `docs/`.

Lot 1 (socle moteur) : analyse du schéma, API de lecture, composants React, démo. Lot 2 (ergonomie et recherche) : thème CSS, accueil recherche + tuiles, recherche multi-tables, listes en tableaux, fiche « dossier ». Lot 3 (MCD SIOUCS) : `analyse --mcd` (modèle objet NatStar), raccourcis à travers une table intermédiaire, seed crédible (`fake`, `seed`), projet `clients/sioucs`. Lot 4 (atelier d'intégration) : console web d'édition des corrections (points d'entrée, libellés, masquage, codes, colonnes d'ouverture) avec portail en mode édition, projet `clients/<nom>/atelier.json`. **Hors périmètre actuel** : listes de valeurs, aperçu au survol, chronologie, suppression logique, purge RGPD, journaux, authentification, mode connecté Oracle.

## Commandes

Toujours depuis la racine. Windows/Git Bash : `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.9-hotspot"` avant Maven. Docker requis (Testcontainers + base de démo).

```bash
./mvnw verify                                   # build + tests Java de tous les modules
./mvnw -pl engine/engine-core -am test          # tests d'un module (-am : avec ses dépendances)
./mvnw -pl engine/engine-api -am test -Dtest=NomDeClasseTest -Dsurefire.failIfNoSpecifiedTests=false   # une seule classe
npm install                                     # workspaces npm : engine/engine-ui, engine/engine-atelier-ui, clients/demo/frontend, clients/sioucs/frontend
npm test -w engine/engine-ui                    # tests UI (Vitest + Testing Library)
npm test -w engine/engine-atelier-ui            # tests de la console de l'atelier
npm run build -w engine/engine-atelier-ui       # tsc + build de la console
npm run build -w engine/engine-ui               # tsc + build de la bibliothèque
npm run build -w clients/demo/frontend          # build du frontend de démo
```

CLI (`engine-cli`, jar exécutable `portail-cli.jar`) :

```bash
./mvnw -q -pl engine/engine-cli -am package -DskipTests
java -jar engine/engine-cli/target/portail-cli.jar analyse --ddl clients/demo/ddl/historique_assurance_vie.sql \
     --overrides clients/demo/overrides.json --out clients/demo/metamodel.json
java -jar engine/engine-cli/target/portail-cli.jar seed --metamodel clients/demo/metamodel.json \
     --jdbc-url jdbc:postgresql://localhost:5433/demo --user demo --password demo --rows 10000
# script d'index recommandés (clés étrangères, recherche) à remettre au DBA : écrit un fichier, ne l'exécute jamais
java -jar engine/engine-cli/target/portail-cli.jar index-script --metamodel clients/demo/metamodel.json --out index.sql [--schema histo]
# analyse en mode connecté (PostgreSQL ; exclusif avec --ddl, les 4 options sont requises ensemble) :
java -jar engine/engine-cli/target/portail-cli.jar analyse --jdbc-url jdbc:postgresql://localhost:5433/demo      --user demo --password demo --schema public --overrides clients/demo/overrides.json --out clients/demo/metamodel.json
# analyse d'un MCD NatStar (export JSON du modèle objet ; exclusif avec --ddl et le mode connecté) :
java -jar engine/engine-cli/target/portail-cli.jar analyse --mcd "Doc de travail/MCD_SIOUCS_mini.json" \
     --overrides clients/sioucs/overrides.json --out clients/sioucs/metamodel.json
```

Lancer la démo de bout en bout (`-am spring-boot:run` ne fonctionne pas : installer d'abord, puis lancer depuis la racine) :

```bash
docker compose -f clients/demo/docker-compose.yml up -d        # PostgreSQL de démo, port 5433
# (générer metamodel.json avec `analyse`, puis `seed` si la base est vide : voir ci-dessus)
./mvnw -pl engine/engine-api -am install -DskipTests
./mvnw -pl clients/demo/backend spring-boot:run                # API sur :8080 (portail.metamodel: ../metamodel.json)
npm run dev -w clients/demo/frontend                           # UI sur :5173, proxy /api -> :8080
```

Démo SIOUCS (`clients/sioucs`, ports distincts : base 5434 `sioucs`/`sioucs`/`sioucs`, API 8081, UI 5174 ; les deux démos tournent ensemble) : même enchaînement avec `docker compose -f clients/sioucs/docker-compose.yml up -d`, `analyse --mcd` ci-dessus, `seed --metamodel clients/sioucs/metamodel.json --jdbc-url jdbc:postgresql://localhost:5434/sioucs --user sioucs --password sioucs --rows 10000`, `./mvnw -pl clients/sioucs/backend spring-boot:run`, `npm run dev -w clients/sioucs/frontend`. Test de bout en bout opt-in `SioucsDemoIT` (`./mvnw -pl clients/sioucs/backend -am verify`) : ignoré sans `clients/sioucs/metamodel.json` ou sans base joignable sur 5434, donc jamais en CI.

Atelier d'intégration (lot 4 ; API sans authentification qui écrit des fichiers : liée à 127.0.0.1) :

```bash
./mvnw -pl engine/engine-atelier -am install -DskipTests
./mvnw -pl engine/engine-atelier spring-boot:run                # API :8090, projet par défaut ../../clients/sioucs (relatif au dossier du module)
./mvnw -pl engine/engine-atelier spring-boot:run -Dspring-boot.run.arguments=--atelier.projet=../../clients/demo   # autre projet
npm run dev -w engine/engine-atelier-ui                         # console sur :5190, http://localhost:5190/#/atelier ; proxy /api et /atelier -> :8090
```

## Architecture

**Moteur (réutilisable) vs projet client.** `engine/` est la bibliothèque générique ; `clients/demo/` et `clients/sioucs/` sont des projets clients qui n'apportent que des données de configuration et du câblage.

- `engine/engine-core` (Java) : lecture du DDL Oracle (tolérante : clauses de stockage, `GRANT`, `/`, etc. ignorés avec avertissement), lecture d'un MCD NatStar (`McdReader`, `McdTypeRule`), introspection d'un schéma PostgreSQL vivant (`PostgresIntrospector`), détection des liens, construction du **métamodèle**, et `seed` (`DemoSchemaWriter`, `FakeDataGenerator` : base de démonstration uniquement).
- `engine/engine-api` (Spring Boot) : accès aux données en lecture seule (`SqlBuilder`, `RowRepository` : requêtes générées, jamais de `SELECT *`) et API REST `/api/v1` — `GET /objets` (avec `count`, nul si le comptage échoue), liste paginée en tableau (`columns` + `values` alignées, filtre `?q=`), fiche (avec `badge`), relations (compteurs ; les relations PARENT portent l'id de la cible ; les raccourcis, `direction: SHORTCUT`, viennent en tête, et la section enfants de la table intermédiaire qu'ils remplacent est masquée), enfants et raccourcis paginés (`/relations/{linkId}`), `GET /recherche?q=&parType=` (résultats groupés par table, `parType` défaut 5 max 20, `direct` renseigné quand la recherche n'a qu'un seul résultat au total ou qu'un identifiant exact désigne une seule fiche, absent si un groupe est incomplet ; 1 500 ms par table, comptés dès le démarrage de sa requête, au-delà desquels le groupe est `incomplete`, réponse bornée à environ 1,8 s ; recherches simultanées servies par un pool de fils dimensionné sur le pool JDBC). Fiche : chaque champ-lien porte `link.label`, le libellé d'affichage de la ligne cible (absent si elle n'existe pas). `q` < 2 caractères → 400. Table inconnue ou ligne absente → 404. Propriété optionnelle `portail.schema` : qualifie les tables (`"schema"."TABLE"`) en mode connecté sur un schéma non par défaut (alternative : `?currentSchema=` dans l'URL JDBC).
- `engine/engine-atelier` (Spring Boot, lot 4) : API `/atelier/api` (`projet`, `analyse`, `corrections`, import CSV avec aperçu, valeurs d'une colonne, `seed` en tâche de fond) ; embarque engine-api avec un `SwappablePortailContextSource` : le métamodèle est remplacé à chaud après chaque analyse ou correction, sans redémarrage. Un projet est un dossier `clients/<nom>` (`atelier.json`, `overrides.json`, `metamodel.json`). `atelier.json` retient la **source** (`type` ddl|mcd|jdbc ; chemin relatif à la racine du dépôt, ou URL/utilisateur/schéma) et **jamais de mot de passe** (redemandé à chaque analyse). Les corrections sont écrites dans `overrides.json` (`OverridesWriter`).
- `engine/engine-cli` : `analyse` (DDL Oracle, MCD NatStar ou schéma PostgreSQL connecté → métamodèle ; sources exclusives), `seed` (génère des données de test) et `index-script` (script SQL d'index recommandés, jamais exécuté).
- `engine/engine-ui` (`@portailgen/engine-ui`, React 19 + TS) : `PortailApp` (props `apiBaseUrl`, `title`, `logoUrl` ; fil d'Ariane persisté en `sessionStorage`), `Home`, `SearchResults`, `TableView`, `DossierFiche`, `RelatedView`, `Header`, `DataTable`, `Pager`, `SearchBox`, `createApi`. Routes par hash : `#/` (accueil : grande recherche + tuiles), `#/recherche?q=`, `#/t/{table}[?q=]`, `#/o/{table}/{id}` (fiche dossier : bandeau + une section par objet lié, 5 lignes + « Voir les N »), `#/o/{table}/{id}/r/{linkId}` (vue complète paginée). Feuille de style `@portailgen/engine-ui/styles.css` à importer : classes `pg-*`, thème par variables `--pg-*` déclarées sur `.pg-app` (couleurs, rayon, police), surchargeables par le client. Consommé en source par les workspaces. `PortailApp` a une prop optionnelle `edition` (interface `Edition`) : sans elle, aucune icône d'édition (portail livré) ; avec elle, points d'entrée, libellés, masquage, codes (`CodesDialog`) et colonnes d'ouverture sont éditables en place.
- `engine/engine-atelier-ui` (`@portailgen/atelier-ui`) : console de l'atelier (`AtelierApp`, `Console`, `ImportCsv`) qui affiche le portail en mode édition.
- `clients/demo` : `ddl/` (schéma Oracle d'historique assurance-vie), `overrides.json`, `docker-compose.yml` (PostgreSQL), `backend/` (Spring Boot qui embarque engine-api), `frontend/` (Vite, importe `styles.css`, `<PortailApp apiBaseUrl="/api/v1" title="Historique assurance vie" />`).
- `clients/sioucs` : portail généré depuis le MCD SIOUCS (source passée en ligne de commande depuis `Doc de travail/`, jamais copiée) ; `overrides.json` (objet central PEPERSON, libellés, colonnes de liste/recherche, raccourcis Personne ↔ Souscription via CLADRROL, indications `fake`/`seed`, colonnes techniques masquées), `docker-compose.yml` (5434), `backend/` (8081, `SioucsDemoIT`), `frontend/` (5174, titre « SIOUCS — historique assurance vie »). Captures : `docs/superpowers/plans/lot3-captures/`.

**Flux du métamodèle.** DDL (+ commentaires de colonnes) → `analyse` → `metamodel.json` (**généré, git-ignoré**) lu au démarrage par le backend (`portail.metamodel`). `overrides.json` (versionné) contient les corrections manuelles (objet central, libellés, nature des liens ; racine `entryPoints` (liste ordonnée des tables d'accueil ; la **recherche est limitée aux points d'entrée**) ; par table : `label`, `displayColumns` (sert aussi de **colonnes d'ouverture** : cellules qui ouvrent la fiche, à défaut la 1re colonne), `columns.<C>.label|hidden|codes` (`codes` : table de décodage code → libellé, le champ affiche alors le libellé), `listColumns` (colonnes des tableaux ; sinon calculées, les `displayColumns` corrigées en tête, sans les colonnes masquées), `searchColumns` (`[]` exclut la table de la recherche ; sinon calculées sans les colonnes masquées ; une liste explicite qui nomme une colonne masquée est gardée, avec avertissement), `badge` `{column, text}` avec `{value}`, affiché si la valeur est non nulle ; pour `seed` seulement : `columns.<C>.fake` (`nom`, `prenom`, `ville`, `codePostal`, `adresse`, `telephone`, `email`, `iban`, `montant`, `dateNaissance`, `datePassee`, `dateFin`, `code`) et `fakeValues` (liste de codes tirés au hasard ; seul, vaut `fake: code` ; avec `dateFin`, `fakeValues[0]` nomme la colonne de date de début : 10 % des lignes remplies, dans la seconde moitié de l'intervalle début → aujourd'hui), colonne alors jamais vide sauf `dateFin` ; `seed` `{mainParent, minPerParent}` : lien de rattachement des lignes générées et minimum de lignes par parent) ; à la racine, `shortcuts` `[{table, via, fromColumn, toColumn, label, viaColumns}]` : sur la fiche de `table`, une section `label` liste les lignes de la cible de `via.toColumn` atteintes par les lignes de `via` dont `fromColumn` pointe vers la fiche (une ligne par ligne de `via`, `viaColumns` en tête) ; une ré-analyse ne les écrase jamais ; les entrées qui visent des tables/colonnes/liens disparus sont ignorées avec avertissement.

**API et contexte.** engine-api lit le métamodèle via `PortailContextSource` (`PortailContext` : MetaModel, RowRepository, TablePages, SearchService) ; ces beans ne sont plus exposés individuellement. L'exécuteur de recherche est un bean partagé `portailSearchExecutor`, non arrêté quand un contexte est remplacé. Champs ajoutés : `entryPoint` (`GET /objets`), `opens` (colonnes de liste), `text` (libellé décodé par `codes`, en plus de `value`).

**Import CSV de libellés** (atelier ; `LabelCsvImport`) : en-têtes `table;colonne;libellé[;code]` (séparateur `;` ou `,`, BOM toléré, accents et casse ignorés dans l'en-tête). Sans `code` : libellé de la colonne ; avec `code` : entrée de `codes`. Aperçu avant application ; lignes rejetées signalées.

**Mode DDL vs mode connecté.** `analyse` lit soit un DDL Oracle (`--ddl`, fichier ou répertoire ; mode DDL, cas de la cible), soit un schéma PostgreSQL vivant (`--jdbc-url --user --password --schema`, via `PostgresIntrospector` ; mode connecté), soit un MCD NatStar (`--mcd fichier.json`, `source` = `mcd:<fichier>`) : les trois sont exclusifs. Seul le mode connecté **Oracle** est hors périmètre. À l'exécution, les données sont lues dans PostgreSQL (noms physiques = noms canoniques Oracle, quotés). L'outil n'écrit jamais dans la base cliente (seule exception : `seed`, base de démo uniquement). `seed` refuse de supprimer des tables existantes si la base n'a pas été créée par un `seed` précédent (table repère `portailgen_demo`) : `--force` pour passer outre (destructif). Le backend lit en lecture seule (`spring.datasource.hikari.read-only: true` dans la démo) ; pour un déploiement client, utiliser en plus un utilisateur de base en lecture seule.

**Format MCD NatStar** (lecteur `McdReader` ; rien de propre à SIOUCS dans le moteur) : une entrée par classe (= table, libellé = `descr` nettoyé de « (Classe historisée) » / « (Attention …) » (par le détecteur ; la mention reste dans le commentaire brut de la table)) ; par attribut, `text` puis `descr` donnent le libellé.
- Type tiré du nom : trigramme retiré (et `_`), puis `R`/`M` devant une lettre de type ; `V`/`C` → texte, `D` → date, `I`/`E` → entier, `F` → décimal ; autre lettre → texte (un avertissement récapitulatif).
- `kind: PRIMARY` (`variable`) → clé primaire ; sans PRIMARY et un seul `*_IIDE` → clé, avec avertissement. `inherit: P` → clé (et lien COMPOSITION) reprise du parent.
- `REFTO` → colonne + clé étrangère (type de la clé cible, entier si la classe cible est absente : colonne sans lien, un avertissement par classe absente) ; `SETOF` et `memory: YES` ignorés.
- Nullabilité : NOT NULL pour la clé et les REFTO internes (hors auto-références), le reste nullable. Pas de longueur.
- `seed` sur un modèle `mcd:` : colonnes d'affichage/recherche jamais vides, dates 1990–aujourd'hui, décimaux ≥ 0 à 2 décimales, lettre `E` ∈ {0,1}, lettre `C` → code court ; héritage 1-1 : au plus une ligne fille par parent.

**Règles à respecter.**
- Tout identifiant SQL vient du métamodèle et est quoté ; les valeurs sont toujours des paramètres liés.
- Détection des liens : colonne `%_R_NomTable` (convention de l'ESF) ou clé étrangère déclarée ; par défaut un lien est une REFERENCE, COMPOSITION seulement sur indice fort.
- Identifiants d'URL opaques (base64url d'un tableau JSON des valeurs de clé) : clés composites et caractères spéciaux font l'aller-retour. Table sans clé primaire : listée mais non ouvrable.
- Libellés métier : override > commentaire de colonne > nom humanisé. Textes d'interface en français. Pagination systématique (défaut 20, max 100).
- Recherche : insensible à la casse et aux accents (même normalisation `lower(translate(...))` en SQL et en Java), jokers LIKE échappés, colonnes numériques comparées par égalité.
- Performance : aucune page ni recherche > 2 s (mesurée sur la démo à 10 000 personnes ; les index sur clés étrangères ne sont pas créés par le moteur : `index-script` les propose au DBA).

## Points ouverts à clarifier plutôt qu'à supposer

- Listes de valeurs « Zetyp » : règle connue (codes rattachés à leur liste par un préfixe de 4 caractères) mais table incomplète et non fournie ; les codes restent affichés bruts.
- Liste des données/tables (recensement « à définir »).
- Règles RGPD de purge (durées de conservation, critères) — non précisées.
- Volumétrie attendue — non renseignée.
- Navigation inverse (enfant → parent) : phrase de l'ESF tronquée ; le lot 1 expose les liens parents/enfants dans les deux sens, à valider.
