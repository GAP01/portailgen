# Lot 1 — Socle moteur : plan de réalisation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** à partir d'un script DDL Oracle (ou d'une base PostgreSQL), produire un métamodèle enrichi, peupler une base PostgreSQL de démonstration avec des données fictives, et naviguer dans un portail React généré (liste de l'objet central → fiche → objets liés dans les deux sens, avec fil d'Ariane).

**Architecture:** monorepo. Un **moteur** (Java : `engine-core` = métamodèle, lecture DDL, introspection, détection, données fictives ; `engine-api` = API REST générique en auto-configuration Spring Boot ; `engine-cli` = commandes `analyse` et `seed`) et un **paquet npm** `engine-ui` (composants React). Un **projet client de démo** (`clients/demo`) embarque le moteur, exactement comme le fera le projet MacifVie. Le métamodèle circule sous forme de fichier JSON ; les corrections manuelles vivent dans un fichier `overrides.json` séparé, réappliqué à chaque analyse.

**Tech Stack:** Java 21, Maven (wrapper), Spring Boot 4.0.x (Web MVC + JDBC), JSQLParser 5.x, Datafaker 2.x, picocli 4.x, Jackson, JUnit 5 + AssertJ + Testcontainers (PostgreSQL 16) ; Node 24, npm workspaces, React 19 + TypeScript + Vite + react-router 7, Vitest + Testing Library ; Docker Compose (PostgreSQL 16). Prendre la dernière version stable de chaque ligne citée.

**Spec:** `docs/superpowers/specs/2026-11-17-generateur-portail-historique-design.md`

## Global Constraints

- Java 21 / Spring Boot / PostgreSQL / React 19 (stack imposée par l'AO).
- **L'outil n'écrit jamais dans la base cliente.** En lot 1, la seule écriture est `seed`, et uniquement dans la base PostgreSQL de démonstration.
- Tous les identifiants SQL (tables, colonnes) proviennent **exclusivement du métamodèle** et sont toujours **quotés** ; les valeurs passent **toujours** en paramètres liés. Un nom de table inconnu du métamodèle → 404.
- Noms canoniques du métamodèle = noms Oracle tels que déclarés (non quotés → MAJUSCULES ; quotés → casse conservée). La base de démo est créée avec ces mêmes noms quotés, donc nom physique = nom canonique.
- Par défaut un lien est une **REFERENCE** ; **COMPOSITION** seulement sur indice fort (voir Tâche 3).
- Une ré-analyse **ne doit jamais écraser** une correction manuelle (`overrides.json`).
- API versionnée sous `/api/v1`, pagination systématique (taille par défaut 20, max 100), jamais de `SELECT *`.
- Libellés affichés en **langage métier** : commentaire de colonne, sinon nom humanisé, sinon override. Textes de l'interface en français.
- Cible de performance : aucune page > **2 s** (mesurée en Tâche 11 sur la démo à 10 000 personnes).
- Hors lot 1 (ne pas implémenter) : recherche, listes de valeurs, aperçu au survol, chronologie, suppression logique, purge, journaux, authentification, mode connecté Oracle.
- Nom de produit non choisi : `groupId` Maven `fr.portailgen`, paquet npm `@portailgen/engine-ui` (provisoires).

## Review Focus

1. **DDL Oracle « réel »** (export SQL Developer / `DBMS_METADATA`) : noms quotés et préfixés par schéma (`"HISTO"."CONTRAT"`), clauses de stockage (`TABLESPACE`, `PCTFREE`, `STORAGE(...)`, `SEGMENT CREATION`), séparateurs `/` de SQL*Plus, instructions `CREATE SEQUENCE`, `GRANT`, `PROMPT`, `SET` → les tables sont lues, le reste est ignoré avec avertissement, jamais d'arrêt. *Test : Tâche 2.*
2. **Clés primaires composites et valeurs de clé contenant `/`, `~`, `%`, espaces ou accents** → l'identifiant d'URL fait l'aller-retour et la fiche s'ouvre. *Tests : Tâches 8 et 9.*
3. **Table sans clé primaire** (fréquent dans l'historique) → elle apparaît dans les objets liés, ses lignes sont listées mais non ouvrables, la détection émet un avertissement. *Tests : Tâches 3 et 9.*
4. **Lien par convention vers une ligne absente** (pas de contrainte, donc orphelins possibles) → la fiche affiche la valeur ; suivre le lien donne « Élément introuvable » (404), jamais une erreur 500. *Test : Tâche 9.*
5. **`overrides.json` qui cite des tables, colonnes ou liens disparus** après une évolution du modèle → ignorés avec avertissement, l'analyse aboutit. *Test : Tâche 4.*

---

## Structure des fichiers

```
pom.xml                                   parent Maven (modules engine/*)
mvnw, .mvn/                               wrapper Maven
package.json                              workspaces npm : engine/engine-ui, clients/demo/frontend
engine/
  engine-core/src/main/java/fr/portailgen/core/
    model/        MetaModel, MetaTable, MetaColumn, MetaLink, SqlType, LinkKind, LinkSource, MetaModelJson
    raw/          RawSchema, RawTable, RawColumn, RawForeignKey
    ddl/          OracleDdlReader, DdlStatementSplitter
    introspect/   PostgresIntrospector
    detect/       Detector, NamingConventionRule, Humanizer, AnalysisReport
    overrides/    Overrides, OverridesMerger
    seed/         DemoSchemaWriter, FakeDataGenerator
  engine-api/src/main/java/fr/portailgen/api/
    RowId, SqlBuilder, RowRepository, ObjetsController, dto/*, PortailAutoConfiguration
  engine-cli/src/main/java/fr/portailgen/cli/
    PortailCli, AnalyseCommand, SeedCommand
  engine-ui/src/
    api.ts, Breadcrumb.tsx, TrailContext.tsx, ObjectList.tsx, Fiche.tsx, Relations.tsx, PortailApp.tsx, index.ts
clients/demo/
  docker-compose.yml                      PostgreSQL 16 de démo (port 5433)
  ddl/historique_assurance_vie.sql        DDL Oracle synthétique
  overrides.json
  backend/  (Spring Boot, dépend de engine-api)   DemoPortalApplication, application.yml
  frontend/ (Vite, dépend de @portailgen/engine-ui) main.tsx
```

---

### Task 1 : Socle du dépôt et métamodèle

**Files:**
- Create: `.gitignore`, `pom.xml`, `mvnw*`, `.mvn/`, `package.json`, `engine/engine-core/pom.xml`
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/model/*.java`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/model/MetaModelJsonTest.java`

**Interfaces:**
- Produces (records, package `fr.portailgen.core.model`) :
  - `enum SqlType { STRING, TEXT, INTEGER, DECIMAL, DATE, TIMESTAMP, BOOLEAN, OTHER }`
  - `enum LinkKind { COMPOSITION, REFERENCE }` ; `enum LinkSource { DECLARED_FK, NAMING_CONVENTION, MANUAL }`
  - `record MetaColumn(String name, String label, SqlType type, String nativeType, Integer length, Integer precision, Integer scale, boolean nullable, boolean hidden)`
  - `record MetaTable(String name, String label, List<MetaColumn> columns, List<String> primaryKey, List<String> displayColumns)` — `primaryKey` vide = table sans clé.
  - `record MetaLink(String id, String fromTable, List<String> fromColumns, String toTable, List<String> toColumns, LinkKind kind, LinkSource source, double confidence)`
  - `record MetaModel(String source, List<MetaTable> tables, List<MetaLink> links, String centralTable)` avec `Optional<MetaTable> table(String name)` (comparaison exacte), `List<MetaLink> linksFrom(String table)`, `List<MetaLink> linksTo(String table)`.
  - `static String MetaLink.idOf(String fromTable, List<String> fromColumns, String toTable)` → `"CONTRAT(ASSURE_R_PERSONNE)->PERSONNE"` (colonnes séparées par `,`).
  - `final class MetaModelJson { static void write(MetaModel, Path); static MetaModel read(Path); }` (Jackson, JSON indenté, ordre stable).

**Prérequis machine :** JDK 21 (ex. `winget install EclipseAdoptium.Temurin.21.JDK`) et Maven 3.9 pour générer le wrapper (`mvn -N wrapper:wrapper`). Docker est déjà présent.

- [ ] **Step 1 : `git init`, `.gitignore` (target/, node_modules/, dist/, *.iml, .idea/), `pom.xml` parent (Java 21, modules `engine/engine-core`), wrapper Maven, `package.json` racine avec `"workspaces": ["engine/engine-ui", "clients/demo/frontend"]`.**
- [ ] **Step 2 : test qui échoue**

```java
@Test void roundTrip(@TempDir Path dir) {
  var model = new MetaModel("test", List.of(new MetaTable("PERSONNE", "Personne",
      List.of(new MetaColumn("ID_PERSONNE", "Id personne", SqlType.INTEGER, "NUMBER", null, 10, 0, false, false)),
      List.of("ID_PERSONNE"), List.of())), List.of(), "PERSONNE");
  MetaModelJson.write(model, dir.resolve("m.json"));
  assertThat(MetaModelJson.read(dir.resolve("m.json"))).isEqualTo(model);
}
@Test void linkId() {
  assertThat(MetaLink.idOf("BENEFICIAIRE", List.of("NUM_CTR"), "CONTRAT")).isEqualTo("BENEFICIAIRE(NUM_CTR)->CONTRAT");
}
```

- [ ] **Step 3 : `./mvnw -pl engine/engine-core test` → FAIL (compilation).**
- [ ] **Step 4 : implémenter les records et `MetaModelJson`.**
- [ ] **Step 5 : `./mvnw -pl engine/engine-core test` → PASS.**
- [ ] **Step 6 : commit** `chore: socle du dépôt et métamodèle`

---

### Task 2 : Lecture d'un DDL Oracle

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/raw/{RawSchema,RawTable,RawColumn,RawForeignKey}.java`
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/ddl/{DdlStatementSplitter,OracleDdlReader}.java`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/ddl/OracleDdlReaderTest.java`, fixture `src/test/resources/ddl/oracle_export.sql`

**Interfaces:**
- Produces :
  - `record RawColumn(String name, String nativeType, Integer length, Integer precision, Integer scale, boolean nullable, String comment)`
  - `record RawTable(String schema, String name, List<RawColumn> columns, List<String> primaryKey, String comment)`
  - `record RawForeignKey(String constraintName, String fromTable, List<String> fromColumns, String toTable, List<String> toColumns, boolean onDeleteCascade)` — `toColumns` vide = « la clé primaire de la cible ».
  - `record RawSchema(List<RawTable> tables, List<RawForeignKey> foreignKeys, List<String> warnings)`
  - `final class OracleDdlReader { RawSchema read(Path fileOrDirectory) }` — un répertoire = tous ses `*.sql` triés par nom.

Règles :
- Découpe en instructions sur `;` hors chaînes/commentaires, et sur une ligne ne contenant que `/`. Ignorer silencieusement `PROMPT`, `SET`, `SPOOL`, `REM` ; ignorer avec avertissement toute autre instruction non gérée (`CREATE SEQUENCE`, `GRANT`, `CREATE INDEX`, `CREATE VIEW`…).
- Gérés : `CREATE TABLE` (colonnes, `NOT NULL`, PK en ligne ou en contrainte, `REFERENCES` en ligne, `CONSTRAINT … FOREIGN KEY … REFERENCES … [ON DELETE CASCADE]`), `ALTER TABLE … ADD [CONSTRAINT x] PRIMARY KEY|FOREIGN KEY …`, `COMMENT ON TABLE|COLUMN … IS '…'` (gérer `''`).
- Identifiants : non quotés → MAJUSCULES ; quotés → tels quels ; préfixe de schéma retiré du nom et rangé dans `RawTable.schema`.
- Si JSQLParser échoue sur un `CREATE TABLE`, retirer tout ce qui suit la parenthèse fermante de la liste des colonnes (clauses de stockage) et réessayer ; si cela échoue encore → avertissement contenant le nom de la table, on continue.
- Types : `VARCHAR2(50 CHAR)` → length 50 ; `NUMBER(15,2)` → precision 15, scale 2 ; `NUMBER` seul → precision/scale null.

- [ ] **Step 1 : fixture `oracle_export.sql`** contenant : un `CREATE TABLE "HISTO"."PERSONNE"` quoté avec clauses `SEGMENT CREATION IMMEDIATE PCTFREE 10 TABLESPACE "USERS" STORAGE(INITIAL 65536)` puis `/` ; un `CREATE TABLE CONTRAT` non quoté avec PK en contrainte ; un `CREATE TABLE BENEFICIAIRE` avec PK composite `(NUM_CTR, NUM_ORDRE)` et FK `ON DELETE CASCADE` vers `CONTRAT` ; un `ALTER TABLE … ADD CONSTRAINT … FOREIGN KEY` ; `COMMENT ON COLUMN CONTRAT.DT_EFF_CTR IS 'Date d''effet du contrat'` ; un `CREATE SEQUENCE`, un `GRANT`, un `PROMPT`, un `SET DEFINE OFF`.
- [ ] **Step 2 : tests qui échouent**

```java
@Test void readsRealWorldExport() {
  RawSchema s = new OracleDdlReader().read(fixture("ddl/oracle_export.sql"));
  assertThat(s.tables()).extracting(RawTable::name).containsExactlyInAnyOrder("PERSONNE", "CONTRAT", "BENEFICIAIRE");
  assertThat(table(s, "PERSONNE").schema()).isEqualTo("HISTO");
  assertThat(table(s, "BENEFICIAIRE").primaryKey()).containsExactly("NUM_CTR", "NUM_ORDRE");
  assertThat(column(s, "CONTRAT", "DT_EFF_CTR").comment()).isEqualTo("Date d'effet du contrat");
  assertThat(column(s, "CONTRAT", "MT_EPARGNE")).extracting(RawColumn::precision, RawColumn::scale).containsExactly(15, 2);
  assertThat(s.foreignKeys()).anySatisfy(fk -> {
    assertThat(fk.fromTable()).isEqualTo("BENEFICIAIRE"); assertThat(fk.onDeleteCascade()).isTrue(); });
  assertThat(s.warnings()).anyMatch(w -> w.contains("SEQUENCE")).anyMatch(w -> w.contains("GRANT"));
}
@Test void unparsableTableIsWarningNotCrash() { /* fixture inline avec un CREATE TABLE volontairement invalide + un valide → 1 table, 1 avertissement citant son nom */ }
```

- [ ] **Step 3 : `./mvnw -pl engine/engine-core test -Dtest=OracleDdlReaderTest` → FAIL.**
- [ ] **Step 4 : implémenter `DdlStatementSplitter` et `OracleDdlReader`.**
- [ ] **Step 5 : relancer → PASS.**
- [ ] **Step 6 : commit** `feat(core): lecture de DDL Oracle`

---

### Task 3 : Détection (schéma brut → métamodèle)

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/detect/{Detector,NamingConventionRule,Humanizer,AnalysisReport}.java`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/detect/DetectorTest.java`

**Interfaces:**
- Consumes : `RawSchema` (Tâche 2), records du modèle (Tâche 1).
- Produces :
  - `record AnalysisReport(MetaModel model, List<String> warnings)`
  - `final class Detector { AnalysisReport detect(RawSchema raw, String source) }`
  - `final class Humanizer { static String humanize(String identifier) }` — `"DT_EFF_CTR"` → `"Dt eff ctr"`.

Règles :
1. **Types** : `VARCHAR2/NVARCHAR2/CHAR/VARCHAR` → STRING ; `CLOB/NCLOB/TEXT` → TEXT ; `NUMBER(p,0)` ou `INTEGER/BIGINT/INT/SMALLINT` → INTEGER ; `NUMBER(p,s>0)` ou `NUMBER` seul ou `NUMERIC/DECIMAL/FLOAT` → DECIMAL ; `DATE` → DATE ; `TIMESTAMP*` → TIMESTAMP ; `BOOLEAN` → BOOLEAN ; autre → OTHER. `nativeType` conserve le type d'origine.
2. **Libellés** : commentaire non vide (trimé), sinon `Humanizer.humanize(nom)`.
3. **Liens déclarés** : chaque `RawForeignKey` → `MetaLink` source `DECLARED_FK`, confiance 1.0 ; `toColumns` vide → PK de la cible.
4. **Liens par convention** (`NamingConventionRule`, insensible à la casse) : pour une colonne dont le nom contient `_R_`, essayer chaque occurrence de `_R_` de gauche à droite ; la première dont le suffixe est le nom d'une table existante l'emporte. La cible doit avoir une PK **à une seule colonne** (sinon avertissement, pas de lien). Ignorer si une FK déclarée couvre déjà exactement cette colonne. Source `NAMING_CONVENTION`, confiance 0.8.
5. **Nature** : COMPOSITION si FK déclarée `ON DELETE CASCADE`, ou si toutes les colonnes source sont `NOT NULL` **et** font partie de la PK de la table source ; sinon REFERENCE.
6. **Objet central** : table ayant le plus de liens entrants distincts (hors auto-liens) ; égalité → ordre alphabétique.
7. **Colonnes d'affichage** : les 2 premières colonnes STRING hors PK et hors colonnes de lien ; à défaut, la PK.
8. **Avertissements** : table sans PK (`"Table JOURNAL_EDITION sans clé primaire : lignes non ouvrables"`), FK déclarée vers table inconnue (lien ignoré).

- [ ] **Step 1 : tests qui échouent** (schéma brut construit en mémoire) :

```java
@Test void conventionLinkTargetsPk()       // CONTRAT.ASSURE_R_PERSONNE → lien CONTRAT(ASSURE_R_PERSONNE)->PERSONNE, toColumns [ID_PERSONNE], NAMING_CONVENTION, REFERENCE, 0.8
@Test void conventionPicksExistingTable()  // colonne X_R_TYPE_R_PERSONNE, tables TYPE_R_PERSONNE absente, PERSONNE présente → cible PERSONNE
@Test void declaredFkWinsOverConvention()  // FK déclarée sur CTR_R_CONTRAT → un seul lien, source DECLARED_FK
@Test void cascadeIsComposition()          // BENEFICIAIRE(NUM_CTR)->CONTRAT : COMPOSITION
@Test void fkInsidePkIsComposition()       // FK NOT NULL incluse dans la PK, sans cascade : COMPOSITION
@Test void plainFkIsReference()            // VERSEMENT(NUM_CTR)->CONTRAT : REFERENCE
@Test void centralIsMostReferenced()       // PERSONNE (3 entrants) vs CONTRAT (2) → "PERSONNE"
@Test void labelsFromCommentOrHumanized()  // DT_EFF_CTR commenté → "Date d'effet du contrat" ; DT_TERME → "Dt terme"
@Test void tableWithoutPkWarns()           // JOURNAL_EDITION : primaryKey vide + avertissement
@Test void displayColumns()                // PERSONNE → ["NOM", "PRENOM"]
```

- [ ] **Step 2 : `./mvnw -pl engine/engine-core test -Dtest=DetectorTest` → FAIL.**
- [ ] **Step 3 : implémenter `Detector`, `NamingConventionRule`, `Humanizer`.**
- [ ] **Step 4 : relancer → PASS.**
- [ ] **Step 5 : commit** `feat(core): détection des liens, libellés et objet central`

---

### Task 4 : Corrections manuelles (`overrides.json`)

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/overrides/{Overrides,OverridesMerger}.java`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/overrides/OverridesMergerTest.java`

**Interfaces:**
- Consumes : `AnalysisReport`, `MetaModel`.
- Produces :
  - `record Overrides(String centralTable, Map<String, TableOverride> tables, Map<String, LinkOverride> links, List<ExtraLink> extraLinks, List<String> removedLinks)` avec `record TableOverride(String label, List<String> displayColumns, Map<String, ColumnOverride> columns)`, `record ColumnOverride(String label, Boolean hidden)`, `record LinkOverride(LinkKind kind)`, `record ExtraLink(String fromTable, List<String> fromColumns, String toTable, List<String> toColumns, LinkKind kind)` ; `static Overrides read(Path)` (fichier absent → vide).
  - `final class OverridesMerger { AnalysisReport merge(AnalysisReport detected, Overrides overrides) }` — les liens ajoutés ont la source `MANUAL`, confiance 1.0, `toColumns` vide → PK cible.

Exemple de format (à reproduire dans `clients/demo/overrides.json`, Tâche 7) :

```json
{ "centralTable": "PERSONNE",
  "tables": { "CONTRAT": { "label": "Contrat", "displayColumns": ["NUM_CTR"],
              "columns": { "DT_TERME": { "label": "Date de terme" } } } },
  "links": { "VERSEMENT(NUM_CTR)->CONTRAT": { "kind": "COMPOSITION" } },
  "extraLinks": [], "removedLinks": [] }
```

- [ ] **Step 1 : tests qui échouent**

```java
@Test void overrideWinsOverDetection()     // libellé DT_TERME → "Date de terme" ; lien VERSEMENT → COMPOSITION ; centralTable appliqué
@Test void reanalysisKeepsOverrides()      // detect + merge deux fois de suite sur le même raw → modèle identique, corrections présentes
@Test void extraAndRemovedLinks()          // un extraLink apparaît (MANUAL) ; un lien de removedLinks disparaît
@Test void staleOverridesAreWarnings()     // table "ANCIENNE", colonne "CONTRAT.X", lien "A(B)->C" inconnus → 3 avertissements, pas d'exception, reste appliqué
```

- [ ] **Step 2 : `./mvnw -pl engine/engine-core test -Dtest=OverridesMergerTest` → FAIL.**
- [ ] **Step 3 : implémenter.**
- [ ] **Step 4 : relancer → PASS.**
- [ ] **Step 5 : commit** `feat(core): corrections manuelles réappliquées à chaque analyse`

---

### Task 5 : Introspection PostgreSQL

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/introspect/PostgresIntrospector.java`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/introspect/PostgresIntrospectorTest.java` (Testcontainers `postgres:16`)

**Interfaces:**
- Produces : `final class PostgresIntrospector { RawSchema read(DataSource ds, String schema) }` — même `RawSchema` que la Tâche 2 ; utilise `DatabaseMetaData` (tables, colonnes, PK, `getImportedKeys` avec `DELETE_RULE` → `onDeleteCascade`) et `pg_catalog.col_description` / `obj_description` pour les commentaires.

- [ ] **Step 1 : test qui échoue** : créer dans le conteneur (identifiants quotés en majuscules) `PERSONNE`, `CONTRAT` (avec commentaire de colonne), `BENEFICIAIRE` (PK composite, FK `ON DELETE CASCADE`) ; vérifier tables, PK composite, commentaire, `onDeleteCascade == true`, et que `new Detector().detect(raw, "pg")` donne les mêmes liens que pour le DDL Oracle équivalent de la Tâche 2.
- [ ] **Step 2 : `./mvnw -pl engine/engine-core test -Dtest=PostgresIntrospectorTest` → FAIL.**
- [ ] **Step 3 : implémenter.**
- [ ] **Step 4 : relancer → PASS** (Docker doit tourner).
- [ ] **Step 5 : commit** `feat(core): introspection PostgreSQL`

---

### Task 6 : Base de démo et données fictives

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/seed/{DemoSchemaWriter,FakeDataGenerator}.java`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/seed/SeedTest.java` (Testcontainers)

**Interfaces:**
- Consumes : `MetaModel`.
- Produces :
  - `final class DemoSchemaWriter { void recreate(DataSource ds, MetaModel model) }` — `DROP … CASCADE` puis `CREATE TABLE` avec noms quotés identiques au métamodèle ; correspondance de types : STRING → `varchar(length|255)`, TEXT → `text`, INTEGER → `bigint`, DECIMAL → `numeric(p,s)` ou `numeric`, DATE → `date`, TIMESTAMP → `timestamp`, BOOLEAN → `boolean`, OTHER → `text` ; PK créées ; **contraintes FK créées uniquement pour les liens `DECLARED_FK`** (les liens par convention restent sans contrainte, comme dans la réalité) ; commentaires recopiés via `COMMENT ON`.
  - `final class FakeDataGenerator { void fill(DataSource ds, MetaModel model, int centralRows, long seed) }` — Datafaker locale `fr` ; déterministe pour un `seed` donné ; insertion par lots JDBC.

Règles de génération :
- Ordre : tri topologique sur les liens (parents d'abord). Cycle (ex. auto-lien `PERSONNE.CONJOINT_R_PERSONNE`) : remplir d'abord les lignes avec la colonne de lien nullable à `NULL`, puis `UPDATE` d'environ 30 % pour pointer vers une autre ligne existante.
- Volume : table centrale = `centralRows` ; chaque table enfant = 0 à 5 lignes par ligne parente (par lien obligatoire principal) ; tables isolées = `centralRows`.
- Valeurs par indice de nom de colonne (insensible à la casse, sur le nom découpé par `_`) : `NOM` → nom de famille, `PRENOM` → prénom, `NAISS` → date entre 1920 et 1990, `DECES` → 40 % renseigné, date postérieure à la naissance, `MT`/`MONTANT` → montant 0–500 000, `CP` → code postal, `VILLE` → ville, `ADR`/`LIGNE` → rue ; sinon selon le type (respect de `length`, `precision`, `scale`).
- PK INTEGER mono-colonne → séquence 1..n ; PK STRING → identifiant unique respectant `length` ; PK composite → valeur parente + numéro d'ordre.
- Environ 2 % des valeurs de liens **par convention** pointent vers un identifiant inexistant (orphelins réalistes, Review Focus 4).

- [ ] **Step 1 : tests qui échouent**

```java
@Test void createsSchemaAndRespectsLinks()   // modèle démo, fill(centralRows=200, seed=42) : tables créées ; COUNT(PERSONNE)=200 ; chaque BENEFICIAIRE référence un CONTRAT existant
@Test void handlesSelfReferenceCycle()       // PERSONNE.CONJOINT_R_PERSONNE rempli partiellement, aucune erreur
@Test void deterministic()                   // deux fill(seed=42) sur bases vierges → même empreinte (md5 de string_agg ordonné de PERSONNE)
@Test void conventionLinksHaveFewOrphans()   // part d'orphelins sur CONTRAT.ASSURE_R_PERSONNE entre 0 % et 5 %, et > 0
```

- [ ] **Step 2 : `./mvnw -pl engine/engine-core test -Dtest=SeedTest` → FAIL.**
- [ ] **Step 3 : implémenter.**
- [ ] **Step 4 : relancer → PASS.**
- [ ] **Step 5 : commit** `feat(core): base de démonstration et données fictives`

---

### Task 7 : Ligne de commande et projet de démo (données)

**Files:**
- Create: `engine/engine-cli/pom.xml`, `engine/engine-cli/src/main/java/fr/portailgen/cli/{PortailCli,AnalyseCommand,SeedCommand}.java`
- Create: `clients/demo/docker-compose.yml`, `clients/demo/ddl/historique_assurance_vie.sql`, `clients/demo/overrides.json`
- Test: `engine/engine-cli/src/test/java/fr/portailgen/cli/AnalyseCommandTest.java`

**Interfaces:**
- Consumes : `OracleDdlReader`, `PostgresIntrospector`, `Detector`, `OverridesMerger`, `MetaModelJson`, `DemoSchemaWriter`, `FakeDataGenerator`.
- Produces (picocli, jar exécutable `engine-cli/target/portail-cli.jar`) :
  - `analyse (--ddl <fichier|répertoire> | --jdbc-url <url> --user <u> --password <p> --schema <s>) [--overrides <fichier>] --out <metamodel.json>` → écrit le métamodèle, affiche les avertissements, code retour 0 (avertissements compris), 2 si erreur d'entrée.
  - `seed --metamodel <metamodel.json> --jdbc-url <url> --user <u> --password <p> [--rows 1000] [--seed 42]`.

DDL synthétique `historique_assurance_vie.sql` (Oracle, conventions volontairement mélangées) :
- `PERSONNE` (`ID_PERSONNE NUMBER(10)` PK, `NOM`, `PRENOM`, `DT_NAISS DATE`, `DT_DECES DATE`, `CONJOINT_R_PERSONNE NUMBER(10)`) — commentaires sur quelques colonnes seulement.
- `"HISTO"."CONTRAT"` quoté avec clauses de stockage (`NUM_CTR VARCHAR2(20 CHAR)` PK, `ASSURE_R_PERSONNE NUMBER(10) NOT NULL` sans contrainte, `CD_PRODUIT VARCHAR2(10)`, `DT_EFF_CTR DATE`, `DT_TERME DATE`, `MT_EPARGNE NUMBER(15,2)`).
- `BENEFICIAIRE` (PK `(NUM_CTR, NUM_ORDRE)`, FK déclarée `NUM_CTR` → `CONTRAT` `ON DELETE CASCADE`, `BENEF_R_PERSONNE NUMBER(10)`, `QUOTE_PART NUMBER(5,2)`).
- `VERSEMENT` (`ID_VERS` PK, `NUM_CTR` FK déclarée par `ALTER TABLE` sans cascade, `DT_VERS DATE`, `MT_VERS NUMBER(15,2)`).
- `ADRESSE` (`ID_ADR` PK, `PERS_R_PERSONNE`, `LIGNE1`, `CP`, `VILLE`).
- `JOURNAL_EDITION` (sans PK : `CTR_R_CONTRAT VARCHAR2(20)`, `DT_EDITION DATE`, `LB_DOC VARCHAR2(100)`).
- Plus un `CREATE SEQUENCE`, un `GRANT` et des `/`.

`docker-compose.yml` : service `postgres:16`, base `demo`, utilisateur/mot de passe `demo`/`demo`, port hôte **5433**.

- [ ] **Step 1 : test qui échoue** : `AnalyseCommandTest` lance `analyse --ddl clients/demo/ddl/historique_assurance_vie.sql --overrides clients/demo/overrides.json --out <tmp>` ; vérifie code 0, 6 tables, `centralTable == "PERSONNE"`, lien `VERSEMENT(NUM_CTR)->CONTRAT` en COMPOSITION (via override), avertissement sur `JOURNAL_EDITION`.
- [ ] **Step 2 : `./mvnw -pl engine/engine-cli -am test` → FAIL.**
- [ ] **Step 3 : implémenter les commandes, écrire le DDL, `overrides.json` et `docker-compose.yml`.**
- [ ] **Step 4 : relancer → PASS.**
- [ ] **Step 5 : vérification manuelle**

```bash
docker compose -f clients/demo/docker-compose.yml up -d
./mvnw -q -pl engine/engine-cli -am package -DskipTests
java -jar engine/engine-cli/target/portail-cli.jar analyse --ddl clients/demo/ddl/historique_assurance_vie.sql --overrides clients/demo/overrides.json --out clients/demo/metamodel.json
java -jar engine/engine-cli/target/portail-cli.jar seed --metamodel clients/demo/metamodel.json --jdbc-url jdbc:postgresql://localhost:5433/demo --user demo --password demo --rows 10000
```

Attendu : `metamodel.json` écrit, avertissements sur `SEQUENCE`, `GRANT`, `JOURNAL_EDITION` ; `seed` termine sans erreur ; 10 000 lignes dans `"PERSONNE"`.
- [ ] **Step 6 : commit** `feat(cli): commandes analyse et seed, projet de démo`

---

### Task 8 : Accès aux données générique

**Files:**
- Create: `engine/engine-api/pom.xml`, `engine/engine-api/src/main/java/fr/portailgen/api/{RowId,SqlBuilder,RowRepository}.java`
- Test: `engine/engine-api/src/test/java/fr/portailgen/api/{RowIdTest,SqlBuilderTest,RowRepositoryTest}.java`

**Interfaces:**
- Consumes : `MetaModel`, `MetaTable`, `MetaLink`.
- Produces :
  - `final class RowId { static String encode(List<Object> pkValues); static List<String> decode(String id) }` — base64url (sans remplissage) d'un tableau JSON de chaînes ; `decode` d'une chaîne invalide → `IllegalArgumentException`.
  - `final class SqlBuilder` (pur, sans JDBC) : `Query selectById(MetaTable t)`, `Query selectPage(MetaTable t, int page, int size)`, `Query selectChildren(MetaTable child, MetaLink link, int page, int size)`, `Query countChildren(MetaTable child, MetaLink link)` ; `record Query(String sql, List<String> paramColumns)`. Colonnes sélectionnées = colonnes non cachées + PK ; identifiants **toujours quotés** (`"` doublé à l'intérieur) ; tri par PK (ou par première colonne si pas de PK) ; `LIMIT ? OFFSET ?`.
  - `final class RowRepository { RowRepository(JdbcTemplate jdbc, MetaModel model); Optional<Map<String,Object>> findById(String table, List<String> pk); Page<Map<String,Object>> page(String table, int page, int size); Page<Map<String,Object>> children(String parentTable, List<String> parentPk, String linkId, int page, int size); long countChildren(String parentTable, List<String> parentPk, String linkId) }` ; `record Page<T>(List<T> items, int page, int size, long total)`.
  - Les valeurs de clé (chaînes) sont converties vers le type de la colonne (`SqlType`) avant d'être liées ; conversion impossible → `Optional.empty()` / page vide (pas d'exception SQL).
  - Table inconnue ou `linkId` inconnu → `UnknownObjectException` (non vérifiée).

- [ ] **Step 1 : tests qui échouent**

```java
// RowIdTest
@Test void roundTripSpecialChars() {
  var v = List.<Object>of("CTR/2024~01 %é", 3);
  assertThat(RowId.decode(RowId.encode(v))).containsExactly("CTR/2024~01 %é", "3");
  assertThat(RowId.encode(v)).matches("[A-Za-z0-9_-]+");
}
// SqlBuilderTest
@Test void quotesIdentifiersAndBindsValues() {
  var q = new SqlBuilder().selectById(contrat);
  assertThat(q.sql()).isEqualTo("SELECT \"NUM_CTR\", \"ASSURE_R_PERSONNE\", \"DT_EFF_CTR\" FROM \"CONTRAT\" WHERE \"NUM_CTR\" = ?");
  assertThat(q.paramColumns()).containsExactly("NUM_CTR");
}
@Test void hiddenColumnsNotSelected()
// RowRepositoryTest (Testcontainers + DemoSchemaWriter + FakeDataGenerator, rows=50, seed=42)
@Test void findsByCompositeKey()        // BENEFICIAIRE par (NUM_CTR, NUM_ORDRE)
@Test void childrenOfContrat()          // children("CONTRAT", pk, "VERSEMENT(NUM_CTR)->CONTRAT", 0, 20).total() == countChildren(...)
@Test void unknownTableThrows()         // findById("pg_user", ...) → UnknownObjectException
@Test void badKeyValueIsEmpty()         // findById("PERSONNE", ["abc"]) → Optional.empty()
@Test void tableWithoutPkPages()        // page("JOURNAL_EDITION", 0, 20) renvoie des lignes
```

- [ ] **Step 2 : `./mvnw -pl engine/engine-api -am test` → FAIL.**
- [ ] **Step 3 : implémenter.**
- [ ] **Step 4 : relancer → PASS.**
- [ ] **Step 5 : commit** `feat(api): accès générique aux données`

---

### Task 9 : API REST et application backend de démo

**Files:**
- Create: `engine/engine-api/src/main/java/fr/portailgen/api/{ObjetsController,PortailAutoConfiguration,PortailProperties}.java`, `engine/engine-api/src/main/java/fr/portailgen/api/dto/*.java`, `engine/engine-api/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- Create: `clients/demo/backend/pom.xml`, `clients/demo/backend/src/main/java/fr/portailgen/demo/DemoPortalApplication.java`, `clients/demo/backend/src/main/resources/application.yml`
- Modify: `pom.xml` (module `clients/demo/backend`)
- Test: `engine/engine-api/src/test/java/fr/portailgen/api/ObjetsControllerTest.java` (Testcontainers + MockMvc)

**Interfaces:**
- Consumes : `RowRepository`, `RowId`, `MetaModelJson`.
- Produces (contrat utilisé par la Tâche 10) — propriété `portail.metamodel` (chemin du `metamodel.json`) :
  - `GET /api/v1/objets` → `[{ "name", "label", "central": bool, "openable": bool }]` (`openable` = la table a une PK)
  - `GET /api/v1/objets/{table}?page=0&size=20` → `{ "items": [RowSummary], "page", "size", "total" }` ; `RowSummary = { "id": string|null, "display": string }` (`display` = valeurs des `displayColumns` jointes par un espace ; `id` null si pas de PK).
  - `GET /api/v1/objets/{table}/{id}` → `{ "table", "tableLabel", "id", "display", "fields": [{ "name", "label", "type", "value", "link": { "table", "id" } | null }] }` — `link` posé sur la **première** colonne de chaque lien sortant dont les valeurs sont non nulles ; valeurs DATE/TIMESTAMP en ISO-8601, DECIMAL en chaîne (pas de perte de précision).
  - `GET /api/v1/objets/{table}/{id}/relations` → `[{ "linkId", "direction": "PARENT"|"CHILDREN", "table", "label", "kind", "count" }]` — PARENT : liens sortants (count 0 ou 1) ; CHILDREN : liens entrants, `label` = libellé de la table enfant.
  - `GET /api/v1/objets/{table}/{id}/relations/{linkId}?page=0&size=20` → page de `RowSummary` des enfants.
  - Erreurs : table, lien ou ligne inconnus, id indécodable → **404** `{ "message": "Élément introuvable" }` ; `size` > 100 → ramené à 100.

- [ ] **Step 1 : tests qui échouent** (`@SpringBootTest` + MockMvc, base peuplée `rows=50, seed=42`) :

```java
@Test void listsObjects()                  // PERSONNE central=true ; JOURNAL_EDITION openable=false
@Test void ficheHasDecodedLinks()          // fiche CONTRAT : champ ASSURE_R_PERSONNE porte link.table="PERSONNE"
@Test void relationsBothDirections()       // PERSONNE : CHILDREN vers CONTRAT, ADRESSE, BENEFICIAIRE ; CONTRAT : PARENT vers PERSONNE
@Test void compositeKeyFiche()             // GET fiche BENEFICIAIRE via RowId.encode([numCtr, 1]) → 200
@Test void orphanLinkIs404NotError()       // CONTRAT orphelin : fiche 200 avec link ; GET link cible → 404 "Élément introuvable"
@Test void injectionAttemptsAre404()       // /api/v1/objets/pg_user, /api/v1/objets/PERSONNE%22%3BDROP → 404, table PERSONNE toujours présente
@Test void pageSizeCapped()                // size=1000 → size=100 dans la réponse
```

- [ ] **Step 2 : `./mvnw -pl engine/engine-api -am test -Dtest=ObjetsControllerTest` → FAIL.**
- [ ] **Step 3 : implémenter contrôleur, DTO, auto-configuration ; application de démo** (`application.yml` : datasource `jdbc:postgresql://localhost:5433/demo`, `portail.metamodel: ../metamodel.json`, port 8080).
- [ ] **Step 4 : relancer → PASS.**
- [ ] **Step 5 : vérification manuelle** : `./mvnw -pl clients/demo/backend -am spring-boot:run` puis `curl -s localhost:8080/api/v1/objets` → liste JSON des 6 objets.
- [ ] **Step 6 : commit** `feat(api): API REST générique et backend de démo`

---

### Task 10 : Composants React (liste, fiche, objets liés)

**Files:**
- Create: `engine/engine-ui/{package.json,tsconfig.json,vite.config.ts}`, `engine/engine-ui/src/{api.ts,ObjectList.tsx,Fiche.tsx,Relations.tsx,index.ts}`
- Test: `engine/engine-ui/src/{Fiche,Relations,ObjectList}.test.tsx` (Vitest + Testing Library, `fetch` simulé)

**Interfaces:**
- Consumes : contrat REST de la Tâche 9.
- Produces (exportés par `index.ts`) :
  - `api.ts` : types `ObjetInfo`, `RowSummary`, `Page<T>`, `FicheData`, `FieldData`, `RelationInfo` (calqués sur la Tâche 9) ; `createApi(baseUrl: string)` → `{ objets(), page(table, page), fiche(table, id), relations(table, id), children(table, id, linkId, page) }` ; une réponse 404 rejette avec `NotFoundError`.
  - `<ObjectList table page onOpen={(table, id) => void} />` — lignes non ouvrables (id null) affichées sans lien ; pagination « Précédent / Suivant ».
  - `<Fiche table id onOpen />` — titre = `display`, sous-titre = `tableLabel` ; champs « libellé : valeur », dates au format `fr-FR`, montants avec 2 décimales ; valeur vide affichée « — » ; champ avec `link` = bouton qui appelle `onOpen` ; `NotFoundError` → message « Élément introuvable ».
  - `<Relations table id onOpen />` — un onglet par relation CHILDREN avec `label (count)`, contenu = `ObjectList` des enfants ; onglet vide → « Aucun élément » ; relations PARENT listées en tête comme liens.

- [ ] **Step 1 : tests qui échouent**

```tsx
test('Fiche affiche libellés métier et lien cliquable', async () => { /* fiche CONTRAT simulée : "Date d'effet du contrat : 01/03/1998" ; clic sur l'assuré → onOpen('PERSONNE', <link.id du champ simulé>) */ })
test('Fiche introuvable', async () => { /* 404 → "Élément introuvable" */ })
test('Relations : onglets avec compteurs', async () => { /* "Versements (142)" ; onglet à 0 → "Aucun élément" */ })
test('ObjectList : ligne sans id non cliquable', async () => { /* id null → pas de bouton */ })
```

- [ ] **Step 2 : `npm test -w engine/engine-ui` → FAIL.**
- [ ] **Step 3 : implémenter (Vite en mode bibliothèque, React en `peerDependencies`).**
- [ ] **Step 4 : relancer → PASS.**
- [ ] **Step 5 : commit** `feat(ui): composants liste, fiche et objets liés`

---

### Task 11 : Navigation, fil d'Ariane et portail de démo de bout en bout

**Files:**
- Create: `engine/engine-ui/src/{TrailContext.tsx,Breadcrumb.tsx,PortailApp.tsx}`, `engine/engine-ui/src/PortailApp.test.tsx`
- Create: `clients/demo/frontend/{package.json,index.html,vite.config.ts,src/main.tsx}`
- Modify: `CLAUDE.md` (section Commandes et Architecture du code)

**Interfaces:**
- Consumes : composants de la Tâche 10.
- Produces :
  - `<PortailApp apiBaseUrl="/api/v1" />` — routes : `/` → `ObjectList` de l'objet central (titre = libellé de la table) ; `/o/:table/:id` → `Fiche` + `Relations` ; `Breadcrumb` au-dessus.
  - Fil d'Ariane : entrée = `{ table, id, display }` ; ouvrir un élément l'ajoute en fin ; ouvrir un élément déjà présent **tronque** le fil jusqu'à lui ; cliquer une entrée y revient (et tronque) ; « Accueil » vide le fil. Persisté dans `sessionStorage` (accès protégé par try/catch) pour survivre à un rechargement.
  - Démo frontend : `main.tsx` rend `<PortailApp apiBaseUrl="/api/v1" />` ; proxy Vite `/api` → `http://localhost:8080`.

- [ ] **Step 1 : tests qui échouent**

```tsx
test('le fil s\'allonge puis se tronque', async () => { /* Accueil → Personne A → Contrat X → Personne A : fil = [Accueil, A] */ })
test('cliquer une entrée du fil y revient', async () => { /* [A, X, B] clic X → [A, X] et fiche X affichée */ })
```

- [ ] **Step 2 : `npm test -w engine/engine-ui` → FAIL.**
- [ ] **Step 3 : implémenter ; créer le frontend de démo.**
- [ ] **Step 4 : relancer → PASS.**
- [ ] **Step 5 : vérification de bout en bout** (base peuplée à 10 000 personnes, Tâche 7) :

```bash
./mvnw -pl clients/demo/backend -am spring-boot:run      # terminal 1
npm run dev -w clients/demo/frontend                     # terminal 2
```

Dans le navigateur : accueil = liste paginée des personnes ; ouvrir une personne → fiche avec libellés métier, onglets Contrats / Adresses / Bénéficiaires avec compteurs ; ouvrir un contrat → lien vers l'assuré, onglets Bénéficiaires / Versements / Journal edition ; revenir par le fil d'Ariane ; suivre un lien orphelin → « Élément introuvable ». **Mesurer** (onglet Réseau) : chaque appel API < 2 s ; si un comptage d'enfants dépasse, noter la requête et l'index manquant pour le lot 2 (ne pas créer d'index dans le moteur).
- [ ] **Step 6 : mettre à jour `CLAUDE.md`** : commandes réelles (build, tests Java d'un module / d'une classe, tests UI, `analyse`, `seed`, lancement de la démo) et architecture du code (moteur / projet client, métamodèle + overrides).
- [ ] **Step 7 : commit** `feat(ui): navigation et fil d'Ariane, portail de démo de bout en bout`
