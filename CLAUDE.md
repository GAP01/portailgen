# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Contexte

POC d'un **portail trentenaire** : un portail web pour gestionnaire qui affiche **toutes** les données d'une base historique, via un **moteur d'IHM générique piloté par le modèle de données** (pas d'écrans codés à la main). Le code sera remis à MacifVie. Stack imposée : Java 21 / Spring Boot / PostgreSQL / React 19.

Documents de cadrage (font foi pour le besoin) : `Appel d'offre.docx` (périmètre, performance, livrables) et `Portail trentenaire.docx` (ESF FEV1889 ; seule la section *Solutions détaillées* est renseignée). Le plan et les rapports de tâches sont dans `.superpowers/sdd/` (git-ignoré) et `docs/`.

Lot 1 (socle moteur) : analyse du schéma, API de lecture, composants React, démo. **Hors lot 1** : recherche, listes de valeurs, aperçu au survol, chronologie, suppression logique, purge RGPD, journaux, authentification, mode connecté Oracle.

## Commandes

Toujours depuis la racine. Windows/Git Bash : `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.9-hotspot"` avant Maven. Docker requis (Testcontainers + base de démo).

```bash
./mvnw verify                                   # build + tests Java de tous les modules
./mvnw -pl engine/engine-core -am test          # tests d'un module (-am : avec ses dépendances)
./mvnw -pl engine/engine-api -am test -Dtest=NomDeClasseTest -Dsurefire.failIfNoSpecifiedTests=false   # une seule classe
npm install                                     # workspaces npm : engine/engine-ui, clients/demo/frontend
npm test -w engine/engine-ui                    # tests UI (Vitest + Testing Library)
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
# analyse en mode connecté (PostgreSQL ; exclusif avec --ddl, les 4 options sont requises ensemble) :
java -jar engine/engine-cli/target/portail-cli.jar analyse --jdbc-url jdbc:postgresql://localhost:5433/demo      --user demo --password demo --schema public --overrides clients/demo/overrides.json --out clients/demo/metamodel.json
```

Lancer la démo de bout en bout (`-am spring-boot:run` ne fonctionne pas : installer d'abord, puis lancer depuis la racine) :

```bash
docker compose -f clients/demo/docker-compose.yml up -d        # PostgreSQL de démo, port 5433
# (générer metamodel.json avec `analyse`, puis `seed` si la base est vide : voir ci-dessus)
./mvnw -pl engine/engine-api -am install -DskipTests
./mvnw -pl clients/demo/backend spring-boot:run                # API sur :8080 (portail.metamodel: ../metamodel.json)
npm run dev -w clients/demo/frontend                           # UI sur :5173, proxy /api -> :8080
```

## Architecture

**Moteur (réutilisable) vs projet client.** `engine/` est la bibliothèque générique ; `clients/demo/` est un projet client qui n'apporte que des données de configuration et du câblage.

- `engine/engine-core` (Java) : lecture du DDL Oracle (tolérante : clauses de stockage, `GRANT`, `/`, etc. ignorés avec avertissement), introspection d'un schéma PostgreSQL vivant (`PostgresIntrospector`), détection des liens, construction du **métamodèle**, et `seed` (`DemoSchemaWriter`, `FakeDataGenerator` : base de démonstration uniquement).
- `engine/engine-api` (Spring Boot) : accès aux données en lecture seule (`SqlBuilder`, `RowRepository` : requêtes générées, jamais de `SELECT *`) et API REST `/api/v1` — `GET /objets`, liste paginée, fiche, relations (onglets avec compteurs ; les relations PARENT portent l'id de la cible), enfants paginés. Table inconnue ou ligne absente → 404. Propriété optionnelle `portail.schema` : qualifie les tables (`"schema"."TABLE"`) en mode connecté sur un schéma non par défaut (alternative : `?currentSchema=` dans l'URL JDBC).
- `engine/engine-cli` : `analyse` (DDL Oracle ou schéma PostgreSQL connecté → métamodèle ; sources exclusives) et `seed` (génère des données de test).
- `engine/engine-ui` (`@portailgen/engine-ui`, React 19 + TS) : `createApi`, `ObjectList`, `Fiche`, `Relations`, `PortailApp` (routage par hash + fil d'Ariane persisté en `sessionStorage`). Consommé en source par les workspaces.
- `clients/demo` : `ddl/` (schéma Oracle d'historique assurance-vie), `overrides.json`, `docker-compose.yml` (PostgreSQL), `backend/` (Spring Boot qui embarque engine-api), `frontend/` (Vite, `<PortailApp apiBaseUrl="/api/v1" />`).

**Flux du métamodèle.** DDL (+ commentaires de colonnes) → `analyse` → `metamodel.json` (**généré, git-ignoré**) lu au démarrage par le backend (`portail.metamodel`). `overrides.json` (versionné) contient les corrections manuelles (objet central, libellés, nature des liens…) ; une ré-analyse ne les écrase jamais ; les entrées qui visent des tables/colonnes/liens disparus sont ignorées avec avertissement.

**Mode DDL vs mode connecté.** `analyse` lit soit un DDL Oracle (`--ddl`, fichier ou répertoire ; mode DDL, cas de la cible), soit un schéma PostgreSQL vivant (`--jdbc-url --user --password --schema`, via `PostgresIntrospector` ; mode connecté) : les deux sont exclusifs. Seul le mode connecté **Oracle** est hors lot 1. À l'exécution, les données sont lues dans PostgreSQL (noms physiques = noms canoniques Oracle, quotés). L'outil n'écrit jamais dans la base cliente (seule exception : `seed`, base de démo uniquement). `seed` refuse de supprimer des tables existantes si la base n'a pas été créée par un `seed` précédent (table repère `portailgen_demo`) : `--force` pour passer outre (destructif). Le backend lit en lecture seule (`spring.datasource.hikari.read-only: true` dans la démo) ; pour un déploiement client, utiliser en plus un utilisateur de base en lecture seule.

**Règles à respecter.**
- Tout identifiant SQL vient du métamodèle et est quoté ; les valeurs sont toujours des paramètres liés.
- Détection des liens : colonne `%_R_NomTable` (convention de l'ESF) ou clé étrangère déclarée ; par défaut un lien est une REFERENCE, COMPOSITION seulement sur indice fort.
- Identifiants d'URL opaques (base64url d'un tableau JSON des valeurs de clé) : clés composites et caractères spéciaux font l'aller-retour. Table sans clé primaire : listée mais non ouvrable.
- Libellés métier : override > commentaire de colonne > nom humanisé. Textes d'interface en français. Pagination systématique (défaut 20, max 100).
- Performance : aucune page > 2 s (mesurée sur la démo à 10 000 personnes ; les index sur clés étrangères ne sont pas créés par le moteur).

## Points ouverts à clarifier plutôt qu'à supposer

- Signification de « Zetyp ».
- Liste des données/tables (recensement « à définir »).
- Règles RGPD de purge (durées de conservation, critères) — non précisées.
- Volumétrie attendue — non renseignée.
- Navigation inverse (enfant → parent) : phrase de l'ESF tronquée ; le lot 1 expose les liens parents/enfants dans les deux sens, à valider.
