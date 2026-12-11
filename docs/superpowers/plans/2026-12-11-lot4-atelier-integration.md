# Lot 4 — Atelier d'intégration : plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Un atelier local (Spring Boot + React) qui analyse la source d'un projet client, génère les données de démo et permet de corriger le paramétrage (points d'entrée, libellés, champs masqués, codes, colonnes d'ouverture) en naviguant dans le portail, avec effet immédiat ; plus, dans le moteur livré, les points d'entrée, le transcodage par liste et la colonne d'ouverture.

**Architecture:** Les nouveaux réglages vivent dans `overrides.json` → `OverridesMerger` → `metamodel.json`, lus par `engine-api` (toujours en lecture seule). `engine-api` lit le métamodèle via une source (`PortailContextSource`) : fixe dans les backends clients, remplaçable à chaud dans `engine-atelier`. L'atelier garde en mémoire le rapport de détection, applique chaque correction à `overrides.json` (via `engine-core`), refusionne, réécrit `metamodel.json` et remplace le contexte servi. `engine-ui` gagne une prop facultative `edition` ; `engine-atelier-ui` l'utilise.

**Tech Stack:** Java 21, Spring Boot (Web MVC, JDBC), Jackson 3 (`tools.jackson`), picocli (CLI existante), Testcontainers PostgreSQL ; React 19, TypeScript, Vite, Vitest + Testing Library.

**Spec:** `docs/superpowers/specs/2026-12-11-lot4-atelier-integration-design.md`

## Global Constraints

- Tout identifiant SQL vient du métamodèle et est quoté ; les valeurs sont toujours des paramètres liés.
- `engine-api` ne gagne **aucun** point d'écriture ; le backend client reste en lecture seule (`hikari.read-only: true`).
- Une ré-analyse n'écrase jamais `overrides.json` ; une correction ne perd aucune autre entrée du fichier.
- Textes d'interface en français. Pagination systématique (défaut 20, max 100). Aucune page > 2 s.
- Sans `entryPoints`, `codes` ni `prop edition`, `clients/demo` et `clients/sioucs` se comportent exactement comme avant (tests existants verts).
- L'atelier n'écrit dans une base que via la génération de démo, avec les garde-fous de `DemoSchemaWriter` (table repère `portailgen_demo`, écrasement seulement après confirmation explicite).
- Ports : atelier 8090 (API) et 5190 (UI Vite, proxy `/api` et `/atelier` → 8090).
- Windows/Git Bash : `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.9-hotspot"` avant Maven.

## Review Focus

- `overrides.json` réel (`clients/sioucs`) : aller-retour lecture → correction → écriture sans perte de `fake`, `fakeValues`, `seed`, `shortcuts`, `badge` (test d'aller-retour sur les deux fichiers clients, tâche 6).
- Correction qui vise une table ou colonne inconnue (requête forgée ou modèle ré-analysé entre-temps) : 400 avec message français, fichier inchangé (tâche 7).
- Libellé saisi vide ou fait d'espaces : vaut « retour au libellé détecté » (suppression de la correction), jamais un libellé vide affiché (tâche 6).
- Requête du portail en cours pendant un remplacement de contexte : elle termine avec l'ancien modèle, sans erreur (tâche 3).
- Valeurs de code non textuelles (colonne INTEGER `0`/`1`, BOOLEAN) : la correspondance se fait sur la représentation texte de la valeur (`String.valueOf`) (tâche 4).

---

## Structure des fichiers

| Fichier | Rôle |
|---|---|
| `engine-core/.../overrides/Overrides.java` | + `entryPoints` (racine), `ColumnOverride.codes` |
| `engine-core/.../model/MetaModel.java`, `MetaColumn.java` | + `entryPoints`, + `codes` |
| `engine-core/.../overrides/OverridesMerger.java` | résolution `entryPoints`, `codes`, codes → indications de seed |
| `engine-core/.../overrides/OverridesWriter.java` (nouveau) | écriture atomique et indentée d'`overrides.json` |
| `engine-core/.../overrides/Correction.java` (nouveau) | corrections unitaires (interface scellée) et leur application à un `Overrides` |
| `engine-core/.../overrides/LabelCsvImport.java` (nouveau) | lecture du CSV de libellés/codes → liste de `Correction` + aperçu |
| `engine-api/.../PortailContext.java`, `PortailContextSource.java` (nouveaux) | contexte (modèle + dépôt + pages + recherche) et sa source |
| `engine-api/.../ObjetsController.java`, `RechercheController.java`, `SearchService.java`, `TablePages.java`, `PortailAutoConfiguration.java`, `dto/*` | lecture via la source ; `entryPoint`, `opens`, `text` |
| `engine-ui/src/*` | accueil filtré, colonne d'ouverture, libellés de codes, prop `edition` |
| `engine/engine-atelier/` (nouveau module Maven) | serveur de l'atelier |
| `engine/engine-atelier-ui/` (nouveau workspace npm) | console + portail en mode édition |
| `clients/sioucs/atelier.json` (nouveau) | source MCD du projet SIOUCS |

---

### Task 1: Points d'entrée dans le moteur (core)

**Files:**
- Modify: `engine/engine-core/src/main/java/fr/portailgen/core/overrides/Overrides.java`
- Modify: `engine/engine-core/src/main/java/fr/portailgen/core/model/MetaModel.java`
- Modify: `engine/engine-core/src/main/java/fr/portailgen/core/overrides/OverridesMerger.java`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/overrides/EntryPointsMergeTest.java`

**Interfaces:**
- Produces: `Overrides.entryPoints()` : `List<String>` (null si absent) ; `MetaModel.entryPoints()` : `List<String>`, jamais null, vide = toutes les tables ; `MetaModel.isEntryPoint(String table)` (`@JsonIgnore`) : vrai si la liste est vide ou contient la table.

- [ ] **Step 1: Write the failing tests** — `EntryPointsMergeTest` :
  - `absentGardeToutesLesTables` : overrides sans `entryPoints` → `model.entryPoints()` vide, `isEntryPoint("PERSONNE")` vrai.
  - `listeConserveOrdre` : `["CONTRAT","PERSONNE"]` → `entryPoints() == List.of("CONTRAT","PERSONNE")`, `isEntryPoint("ADRESSE")` faux.
  - `tableInconnueIgnoreeAvecAvertissement` : `["PERSONNE","FANTOME"]` → `["PERSONNE"]`, un avertissement contenant `FANTOME`.
  - `listeVideTraiteeCommeAbsente` : `[]` → `entryPoints()` vide, un avertissement contenant `entryPoints`.
  - `jsonAllerRetour` : `MetaModelJson.write` puis `read` conserve `entryPoints`.
- [ ] **Step 2: Run** `./mvnw -pl engine/engine-core -am test -Dtest=EntryPointsMergeTest -Dsurefire.failIfNoSpecifiedTests=false` — Expected: échec de compilation (`entryPoints` absent).
- [ ] **Step 3: Implement** : composant `List<String> entryPoints` ajouté **en dernier** à `Overrides` et à `MetaModel` (constructeurs existants conservés, délégant avec `null` / `List.of()`) ; normalisation null → `List.of()` dans `MetaModel` ; résolution dans `OverridesMerger.merge`.
- [ ] **Step 4: Run** la même commande puis `./mvnw -pl engine/engine-core -am test` — Expected: PASS, tous les tests existants verts.
- [ ] **Step 5: Commit** `feat(core): points d'entrée (entryPoints) dans les overrides et le métamodèle`

### Task 2: Transcodage par liste (core)

**Files:**
- Modify: `Overrides.java` (`ColumnOverride`), `MetaColumn.java`, `OverridesMerger.java`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/overrides/CodesMergeTest.java`

**Interfaces:**
- Produces: `Overrides.ColumnOverride.codes()` : `Map<String,String>` (null si absent, ordre conservé : `LinkedHashMap`) ; `MetaColumn.codes()` : `Map<String,String>`, jamais null ; `MetaColumn.codeLabel(Object value)` (`@JsonIgnore`) : `String` libellé ou null, clé = `String.valueOf(value)`.

- [ ] **Step 1: Write the failing tests** — `CodesMergeTest` :
  - `codesAppliques` : colonne `FAM` avec `{"FV1":"Famille vie individuelle"}` → `codes()` égal, `codeLabel("FV1")` = `"Famille vie individuelle"`, `codeLabel("FV9")` null.
  - `codeNumerique` : colonne INTEGER avec `{"0":"Non","1":"Oui"}` → `codeLabel(1)` = `"Oui"`, `codeLabel(1L)` = `"Oui"`.
  - `codesAlimententLeSeed` : colonne avec `codes` et sans `fake`/`fakeValues` → `seedHints().tables().get(T).columns().get(C)` = `ColumnFake("code", ["0","1"])` ; avec `fakeValues` explicites → ces `fakeValues` gagnent.
  - `colonneInconnueAvertit` : `codes` sur colonne absente → avertissement, rien appliqué.
- [ ] **Step 2: Run** `-Dtest=CodesMergeTest` — Expected: échec de compilation.
- [ ] **Step 3: Implement** : `codes` ajouté en dernier à `ColumnOverride` (constructeurs à 2 et 4 arguments conservés) et à `MetaColumn` (constructeur à 9 arguments conservé, `codes = Map.of()`) ; application dans `applyTable` ; règle seed dans `buildSeedHints`.
- [ ] **Step 4: Run** `./mvnw -pl engine/engine-core -am test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat(core): transcodage par liste de codes (columns.<C>.codes)`

### Task 3: Contexte du portail remplaçable (engine-api, sans changement de comportement)

**Files:**
- Create: `engine/engine-api/src/main/java/fr/portailgen/api/PortailContext.java`, `PortailContextSource.java`
- Modify: `ObjetsController.java`, `RechercheController.java`, `SearchService.java`, `PortailAutoConfiguration.java`
- Test: `engine/engine-api/src/test/java/fr/portailgen/api/PortailContextSourceTest.java` ; tests existants adaptés au nouveau constructeur

**Interfaces:**
- Produces:
  - `public record PortailContext(MetaModel model, RowRepository repo, TablePages pages, SearchService search)` avec `static PortailContext of(MetaModel m, JdbcTemplate jdbc, String schema, ExecutorService searchExecutor)`.
  - `public interface PortailContextSource { PortailContext current(); static PortailContextSource fixed(PortailContext c) }`.
  - `public final class SwappablePortailContextSource implements PortailContextSource` : `void replace(PortailContext next)` (`AtomicReference`).
  - `SearchService(MetaModel, RowRepository, TablePages, Duration, ExecutorService shared)` : n'arrête pas un exécuteur partagé dans `close()`.
  - `ObjetsController(PortailContextSource)`, `RechercheController(PortailContextSource)` ; chaque méthode lit `source.current()` **une fois** au début et n'utilise que ce contexte.
  - `PortailAutoConfiguration` : bean `PortailContextSource` fixe (`@ConditionalOnMissingBean`) + exécuteur de recherche partagé (`portailSearchExecutor`, fermé à l'arrêt).
- [ ] **Step 1: Write the failing test** — `PortailContextSourceTest.remplacementEnCoursDeRequete` : avec un `SwappablePortailContextSource` sur un modèle A (Testcontainers, comme `ObjetsControllerTest`), appeler `controller.objects()` → libellés de A ; `replace(B)` (même table, libellé changé) ; `objects()` → libellé de B. Et `remplacementNeCassePasLaRecherche` : 20 recherches concurrentes pendant 5 `replace` successifs → aucune exception.
- [ ] **Step 2: Run** `./mvnw -pl engine/engine-api -am test -Dtest=PortailContextSourceTest -Dsurefire.failIfNoSpecifiedTests=false` — Expected: échec de compilation.
- [ ] **Step 3: Implement** le refactoring ; le backend client garde exactement les mêmes endpoints et réponses.
- [ ] **Step 4: Run** `./mvnw -pl engine/engine-api -am test` puis `./mvnw -pl clients/demo/backend,clients/sioucs/backend -am verify` — Expected: PASS.
- [ ] **Step 5: Commit** `refactor(api): métamodèle lu via PortailContextSource (remplaçable à chaud)`

### Task 4: API — points d'entrée, colonne d'ouverture, libellés de codes

**Files:**
- Modify: `dto/ObjectSummary.java`, `dto/ColumnInfo.java`, `dto/Cell.java`, `dto/FieldValue.java`, `TablePages.java`, `ObjetsController.java`, `SearchService.java`
- Test: `ObjetsControllerTest.java`, `TablePagesTest.java`, `RechercheControllerTest.java` (nouveaux cas)

**Interfaces:**
- Produces (JSON) : `ObjectSummary.entryPoint: boolean` ; `ColumnInfo.opens: boolean` ; `Cell.text: String|null` ; `FieldValue.text: String|null` (libellé de code si la valeur est transcodée, sinon null ; la valeur brute reste dans `value`).
- Règles : `GET /objets` trie les points d'entrée d'abord, dans l'ordre de `entryPoints` (sinon tri actuel). `opens` vrai pour les colonnes listées dans `displayColumns` de la table de la page (repli : première colonne si aucune n'est dans la page) et seulement si la table est ouvrable ; pour une page de raccourci, colonnes d'affichage de la table cible. `GET /recherche` n'interroge que les tables `model.isEntryPoint(t)` ayant des `searchColumns`.
- [ ] **Step 1: Write the failing tests** :
  - `ObjetsControllerTest.pointsEntreeEnTete` : `entryPoints=["CONTRAT","PERSONNE"]` → `objects()` commence par CONTRAT puis PERSONNE, `entryPoint` vrai pour eux seuls.
  - `TablePagesTest.colonnesOuvrantes` : table PERSONNE `displayColumns=[NOM,PRENOM]`, liste `[ID,NOM,PRENOM,VILLE]` → `opens` = `[false,true,true,false]` ; `displayColumns` hors liste → seule la première est `true`.
  - `TablePagesTest.libelleDeCode` : colonne `FAM` codes `{"FV1":"Famille vie"}`, valeur `FV1` → `Cell.text="Famille vie"`, `value="FV1"` ; valeur `FV9` → `text` null.
  - `ObjetsControllerTest.ficheTranscodee` : `FieldValue.text` renseigné pour une colonne codée.
  - `RechercheControllerTest.rechercheLimiteeAuxPointsEntree` : un nom présent dans PERSONNE et ADRESSE, `entryPoints=["PERSONNE"]` → un seul groupe, PERSONNE.
- [ ] **Step 2: Run** `./mvnw -pl engine/engine-api -am test` — Expected: FAIL sur ces cas.
- [ ] **Step 3: Implement** (calcul de `text` via `MetaColumn.codeLabel` dans `TablePages` et `ObjetsController.fiche`).
- [ ] **Step 4: Run** `./mvnw -pl engine/engine-api -am test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat(api): points d'entrée, colonnes d'ouverture et libellés de codes`

### Task 5: Portail — accueil, colonne d'ouverture, codes (engine-ui)

**Files:**
- Modify: `engine/engine-ui/src/api.ts`, `Home.tsx`, `DataTable.tsx`, `DossierFiche.tsx`, `format.ts`, `styles.css`
- Test: `Home.test.tsx`, `DataTable.test.tsx`, `DossierFiche.test.tsx`

**Interfaces:**
- Consumes: JSON de la tâche 4.
- Produces: `ObjetInfo.entryPoint: boolean` ; `ColumnInfo.opens: boolean` ; `Cell.text?: string | null` ; `FieldData.text?: string | null` ; `formatCell(type, value, text)` : affiche `text` s'il existe, sinon le formatage actuel.
- [ ] **Step 1: Write the failing tests** :
  - `Home.test` « n'affiche que les points d'entrée » : 3 objets dont 2 `entryPoint` → 2 tuiles, dans l'ordre reçu.
  - `DataTable.test` « ouvre depuis les colonnes opens » : colonnes `[ID(opens:false), NOM(opens:true)]` → bouton `pg-link` sur NOM, pas sur ID ; clic → `onOpen(table, id)`.
  - `DataTable.test` et `DossierFiche.test` « affiche le libellé de code » : `text: "Famille vie"`, `value: "FV1"` → texte visible `Famille vie`, attribut `title="FV1"`.
- [ ] **Step 2: Run** `npm test -w engine/engine-ui` — Expected: FAIL sur ces cas.
- [ ] **Step 3: Implement.** L'accueil conserve l'ordre de l'API (plus de tri local).
- [ ] **Step 4: Run** `npm test -w engine/engine-ui` puis `npm run build -w clients/sioucs/frontend` — Expected: PASS, build OK.
- [ ] **Step 5: Commit** `feat(ui): accueil par points d'entrée, colonnes d'ouverture, libellés de codes`

### Task 6: Corrections, écriture d'`overrides.json` et import CSV (core)

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/overrides/OverridesWriter.java`, `Correction.java`, `LabelCsvImport.java`
- Test: `OverridesWriterTest.java`, `CorrectionTest.java`, `LabelCsvImportTest.java` (même paquet, `src/test`)

**Interfaces:**
- Produces:
  - `OverridesWriter.write(Overrides o, Path file)` : JSON indenté 2 espaces, champs null et collections vides omis, écriture dans `file + ".tmp"` puis `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`.
  - `sealed interface Correction` avec records `EntryPoint(String table, boolean active, Integer position)`, `TableLabel(String table, String label)`, `ColumnLabel(String table, String column, String label)`, `ColumnHidden(String table, String column, boolean hidden)`, `ColumnCodes(String table, String column, Map<String,String> codes)`, `OpenColumns(String table, List<String> columns)` ; méthode `Overrides applyTo(Overrides o)`. Libellé null ou blanc → suppression de la correction ; une `ColumnOverride` entièrement vide est retirée ; `OpenColumns` écrit `displayColumns`. Sérialisation JSON avec propriété de type `"type"` (`entryPoint`, `tableLabel`, `columnLabel`, `columnHidden`, `columnCodes`, `openColumns`).
  - `LabelCsvImport.read(Reader in)` → `LabelCsvImport.Result(List<Correction> corrections, List<String> rejected)` : séparateur `;` ou `,` détecté sur l'en-tête, en-têtes `table`, `colonne`, `libellé` [, `code`] (casse et accents ignorés), UTF-8 avec ou sans BOM ; `colonne` vide → `TableLabel` ; `code` renseigné → regroupé en un `ColumnCodes` par colonne (fusion avec les codes existants faite par l'atelier).
- [ ] **Step 1: Write the failing tests** :
  - `OverridesWriterTest.allerRetourSansPerte` : pour `clients/demo/overrides.json` et `clients/sioucs/overrides.json`, `read` → `write` (fichier temporaire) → `read` donne un `Overrides` égal (`equals` des records).
  - `CorrectionTest` : un cas par record (application, puis suppression par libellé `"  "`, retrait d'une `ColumnOverride` vide, `EntryPoint` avec position 0 insère en tête, `active=false` retire) ; et `fakeConserve` : `ColumnLabel` sur `PER_VNOM` garde `fake: "nom"`.
  - `LabelCsvImportTest` : en-tête `table;colonne;libellé` + 3 lignes → 2 `ColumnLabel` + 1 `TableLabel` ; séparateur `,` ; BOM ; ligne à 2 champs → `rejected` contient le numéro de ligne ; lignes `table;colonne;code;libellé` → un `ColumnCodes` avec 2 entrées.
- [ ] **Step 2: Run** `./mvnw -pl engine/engine-core -am test` — Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -pl engine/engine-core -am test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat(core): corrections unitaires, écriture atomique des overrides, import CSV de libellés`

### Task 7: Module `engine-atelier` — projet, analyse, corrections à chaud

**Files:**
- Create: `engine/engine-atelier/pom.xml` (dépend d'`engine-api`, `postgresql`, `spring-boot-starter-webmvc`, plugin `spring-boot-maven-plugin`), module ajouté à la racine `pom.xml`
- Create: `engine/engine-atelier/src/main/java/fr/portailgen/atelier/AtelierApplication.java`, `AtelierProject.java`, `AtelierSource.java`, `AtelierService.java`, `AtelierController.java`, `AtelierPortalConfig.java`
- Create: `engine/engine-atelier/src/main/resources/application.yml` (`server.port: 8090`, `atelier.projet: ../../clients/sioucs` par défaut, surchargeable `--atelier.projet=`)
- Create: `clients/sioucs/atelier.json` : `{"source": {"type": "mcd", "path": "Doc de travail/MCD_SIOUCS_mini.json"}}` (chemin relatif à la racine du dépôt)
- Test: `engine/engine-atelier/src/test/java/fr/portailgen/atelier/AtelierIT.java`

**Interfaces:**
- Consumes: `Correction`, `OverridesWriter`, `LabelCsvImport` (tâche 6) ; `SwappablePortailContextSource`, `PortailContext.of` (tâche 3) ; `Detector`, `OverridesMerger`, lecteurs de source.
- Produces:
  - `AtelierProject.load(Path dir)` (`dir` = `clients/<nom>` ; racine du dépôt = `dir/../..`, base des chemins relatifs d'`atelier.json`) : lit `backend/src/main/resources/application.yml` (`spring.datasource.url|username|password`, `portail.schema`), `overrides.json`, `metamodel.json`, `atelier.json` ; `Path overrides()`, `Path metamodel()`.
  - `AtelierSource` record `(String type, String path, String jdbcUrl, String user, String schema)` ; `type` ∈ `ddl|mcd|jdbc` ; jamais de mot de passe persisté.
  - `AtelierService` : `AnalysisSummary analyse(AtelierSource s, String password)` ; `List<String> apply(Correction c)` (synchronisé : relit `overrides.json`, applique, écrit, refusionne avec le rapport détecté en mémoire, écrit `metamodel.json`, `replace` du contexte ; renvoie les avertissements) ; `ImportPreview previewCsv(String csv)` / `List<String> applyCsv(String csv)` (une seule écriture) ; `TableColumns columns(String table)` ; `List<ValueCount> distinctValues(String table, String column)` (200 max, `SELECT "c", count(*) ... GROUP BY "c" ORDER BY 2 DESC LIMIT 200`, identifiants issus du métamodèle).
  - Endpoints `/atelier/api` : `GET /projet` (nom, source, base, état de l'analyse) ; `POST /analyse` `{source, password?}` → `{tables, columns, links, centralTable, warnings}` ; `PUT /corrections` (corps = une `Correction`) → `{warnings}` ; `POST /import/apercu` (texte CSV) → `{lignes, changements:[{table,colonne,avant,apres}], rejetees}` ; `POST /import` → `{warnings}` ; `GET /tables/{t}` → `[{name, label, detectedLabel, hidden, codes, opens}]` ; `GET /tables/{t}/colonnes/{c}/valeurs` → `[{value, count}]`. Table/colonne inconnue → 400 `{"message": "..."}` en français, fichier inchangé.
  - Au démarrage : si `atelier.json` désigne une source fichier lisible → analyse automatique ; sinon chargement de `metamodel.json` existant (rapport détecté absent : `PUT /corrections` → 409 « Relancez l'analyse »).
  - `AtelierPortalConfig` déclare `SwappablePortailContextSource`, `ObjetsController`, `RechercheController` sous `/api/v1` (sans `portail.metamodel`).
- [ ] **Step 1: Write the failing test** — `AtelierIT` (Testcontainers ; projet temporaire copié depuis une petite fixture DDL de `engine-core/src/test/resources`, seedé avec `DemoSchemaWriter`/`FakeDataGenerator`) :
  - `analysePuisCorrectionVisibleImmediatement` : `POST /analyse` (type ddl) → 200 ; `PUT /corrections` `{"type":"columnLabel","table":"PERSONNE","column":"NOM","label":"Nom de famille"}` → `GET /api/v1/objets/PERSONNE/{id}` montre `Nom de famille` ; `overrides.json` et `metamodel.json` du projet contiennent la correction.
  - `pointEntreeEtRecherche` : `entryPoint` PERSONNE actif → `GET /api/v1/objets` n'a qu'un `entryPoint:true`.
  - `correctionInconnue` : colonne `FANTOME` → 400, `overrides.json` octet pour octet inchangé.
  - `importCsv` : aperçu puis import de 2 libellés → visibles dans `/api/v1`.
  - `valeursDistinctes` : `GET /tables/PERSONNE/colonnes/VILLE/valeurs` → ≤ 200 entrées triées par `count` décroissant.
- [ ] **Step 2: Run** `./mvnw -pl engine/engine-atelier -am verify` — Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw -pl engine/engine-atelier -am verify` — Expected: PASS.
- [ ] **Step 5: Commit** `feat(atelier): serveur de l'atelier, analyse et corrections à chaud`

### Task 8: Génération des données depuis l'atelier

**Files:**
- Create: `engine/engine-atelier/src/main/java/fr/portailgen/atelier/SeedJob.java`
- Modify: `AtelierController.java`
- Test: `AtelierIT.java` (nouveaux cas)

**Interfaces:**
- Produces: `POST /atelier/api/seed` `{rows, seed, force}` → 202 `{state:"RUNNING"}` ; `GET /atelier/api/seed` → `{state: IDLE|RUNNING|DONE|FAILED|REFUSED, message, warnings}` ; une seule génération à la fois (409 sinon). `REFUSED` quand `NotADemoDatabaseException` : message de `DemoSchemaWriter` repris. Utilise une `PGSimpleDataSource` distincte (écriture), jamais la connexion du portail. À la fin, `replace` du contexte (comptes à jour).
- [ ] **Step 1: Write the failing tests** : `seedRefuseSansForce` (base avec une table étrangère → `REFUSED`, table intacte) ; `seedTermine` (`rows: 50` → `DONE`, `GET /api/v1/objets` compte 50 sur la table centrale) ; `seedConcurrent` → 409.
- [ ] **Step 2: Run** `./mvnw -pl engine/engine-atelier -am verify` — Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** même commande — Expected: PASS.
- [ ] **Step 5: Commit** `feat(atelier): génération des données de démonstration en tâche de fond`

### Task 9: Mode édition dans `engine-ui`

**Files:**
- Create: `engine/engine-ui/src/edition.ts`
- Modify: `PortailApp.tsx`, `Home.tsx`, `DossierFiche.tsx`, `DataTable.tsx`, `index.ts`, `styles.css`
- Test: `engine/engine-ui/src/Edition.test.tsx`

**Interfaces:**
- Produces (`edition.ts`, exporté par `index.ts`) :
  ```ts
  export type Correction =
    | { type: 'entryPoint'; table: string; active: boolean; position?: number }
    | { type: 'tableLabel'; table: string; label: string | null }
    | { type: 'columnLabel'; table: string; column: string; label: string | null }
    | { type: 'columnHidden'; table: string; column: string; hidden: boolean }
    | { type: 'columnCodes'; table: string; column: string; codes: Record<string, string> }
    | { type: 'openColumns'; table: string; columns: string[] };
  export interface EditColumn { name: string; label: string; detectedLabel: string; hidden: boolean; codes: Record<string, string>; opens: boolean }
  export interface Edition {
    apply(c: Correction): Promise<string[]>;            // avertissements
    columns(table: string): Promise<EditColumn[]>;
    values(table: string, column: string): Promise<{ value: string; count: number }[]>;
  }
  ```
  `PortailAppProps.edition?: Edition`. Après chaque `apply` réussi, `PortailApp` incrémente une clé de rafraîchissement qui recharge l'écran courant.
- Comportement : accueil — tuiles points d'entrée avec bouton « Retirer des points d'entrée » (📌), autres tables en grisé (`pg-tile-off`) avec « Ajouter aux points d'entrée » ; crayon de libellé de table. Fiche — crayon par champ (saisie sur place, Entrée valide, Échap annule, vide = libellé détecté), œil (masquer/afficher), bouton « Codes » (dialogue listant `values()` avec un champ libellé par valeur, enregistrement = un `columnCodes`) ; champs masqués (de `columns()`) listés en grisé sans valeur. Tableaux — icône sur l'en-tête « ouvre la fiche » (bascule dans `openColumns`). Tous les contrôles ont un `aria-label` français.
- [ ] **Step 1: Write the failing tests** (`Edition.test.tsx`, API et edition simulées) :
  - « sans edition, aucun contrôle » : aucun bouton `aria-label` contenant « Renommer », « Masquer », « points d'entrée ».
  - « épingle d'accueil » : clic sur « Ajouter aux points d'entrée » d'ADRESSE → `apply({type:'entryPoint', table:'ADRESSE', active:true})`.
  - « renommer un champ » : clic « Renommer Nom », saisie `Nom de famille`, Entrée → `apply({type:'columnLabel', table:'PERSONNE', column:'NOM', label:'Nom de famille'})` ; Échap → aucun appel ; saisie vide → `label: null`.
  - « masquer » : clic « Masquer Ville » → `apply({type:'columnHidden', ..., hidden:true})` ; champ masqué de `columns()` affiché grisé avec « Afficher ».
  - « codes » : ouverture du dialogue, `values()` → 2 lignes, saisie de 2 libellés, Enregistrer → `columnCodes` avec ces 2 entrées.
  - « rafraîchit après correction » : `api.fiche` rappelé après `apply`.
- [ ] **Step 2: Run** `npm test -w engine/engine-ui` — Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test -w engine/engine-ui` et `npm run build -w engine/engine-ui` — Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): mode édition facultatif (points d'entrée, libellés, masquage, codes, colonnes d'ouverture)`

### Task 10: Interface de l'atelier (`engine-atelier-ui`)

**Files:**
- Create: `engine/engine-atelier-ui/package.json` (`@portailgen/atelier-ui`, dépend de `@portailgen/engine-ui`), `index.html`, `vite.config.ts` (port 5190 strict, proxy `/api` et `/atelier` → `http://localhost:8090`), `tsconfig.json`, `src/main.tsx`, `src/atelierApi.ts`, `src/Console.tsx`, `src/ImportCsv.tsx`, `src/AtelierApp.tsx`
- Modify: racine `package.json` (workspace ajouté)
- Test: `engine/engine-atelier-ui/src/Console.test.tsx`, `ImportCsv.test.tsx` (Vitest, configuration copiée d'`engine-ui`)

**Interfaces:**
- Consumes: endpoints des tâches 7–8 ; `PortailApp`, `Edition` (tâche 9).
- Produces: `createAtelierApi(base = '/atelier/api')` → `{ projet(), analyse(source, password?), apply(c), previewCsv(text), importCsv(text), columns(t), values(t,c), seed(req), seedState() }` ; `AtelierApp` route `#/atelier` → `Console`, tout autre hash → `PortailApp` avec `edition` et un bandeau « Mode édition : vos corrections sont enregistrées dans overrides.json » + lien « Retour à la console ».
- Console (maquette `atelier-parcours.html`) : bloc Source (type ddl/mcd/jdbc, chemin ou URL/utilisateur/schéma + mot de passe non mémorisé, « Analyser », bilan, avertissements) ; bloc Données de démonstration (nombre, « Générer les données », état interrogé toutes les 2 s tant que `RUNNING`, sur `REFUSED` bouton « Écraser quand même » derrière `window.confirm`) ; bloc Libellés (import CSV : choix du fichier, aperçu des changements, « Appliquer ») ; bloc Portail (« Ouvrir le portail en mode édition »).
- [ ] **Step 1: Write the failing tests** : `Console.test` « analyse affiche le bilan » (api simulée → texte `15 tables`) ; « seed refusé propose l'écrasement » ; `ImportCsv.test` « aperçu puis application » (`previewCsv` puis `importCsv` appelés avec le contenu du fichier).
- [ ] **Step 2: Run** `npm install` puis `npm test -w engine/engine-atelier-ui` — Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npm test -w engine/engine-atelier-ui` et `npm run build -w engine/engine-atelier-ui` — Expected: PASS.
- [ ] **Step 5: Commit** `feat(atelier-ui): console et portail en mode édition`

### Task 11: Démo SIOUCS de bout en bout et documentation

**Files:**
- Modify: `CLAUDE.md` (commandes de l'atelier, `entryPoints`, `codes`, `opens`, `text`, modules), `README.md` (section atelier)
- Create: `docs/superpowers/plans/lot4-captures/` (captures sur données fictives)

- [ ] **Step 1: Lancer** : base SIOUCS (`docker compose -f clients/sioucs/docker-compose.yml up -d`), `./mvnw -pl engine/engine-atelier -am install -DskipTests`, `./mvnw -pl engine/engine-atelier spring-boot:run` (projet par défaut `../../clients/sioucs`, relatif au dossier du module), `npm run dev -w engine/engine-atelier-ui`. Expected: http://localhost:5190/#/atelier affiche la console, analyse SIOUCS automatique OK.
- [ ] **Step 2: Jouer le scénario** dans le navigateur : points d'entrée réduits à Personne et Souscription ; renommer un champ ; masquer un champ ; saisir des codes sur `PER_CFAMVIE` ; importer un CSV de 3 libellés ; régler la colonne d'ouverture de Souscription sur le N°. Expected: chaque correction visible sans rechargement manuel, en moins d'une seconde.
- [ ] **Step 3: Vérifier le portail livré** : relancer `clients/sioucs/backend` et le frontend 5174 → même accueil, mêmes libellés, codes et colonnes ; aucune icône d'édition.
- [ ] **Step 4: Run** `./mvnw verify` et `npm test --workspaces --if-present` — Expected: PASS.
- [ ] **Step 5: Commit** `docs: atelier d'intégration (lot 4), commandes et captures` — sans commiter les corrections de démo d'`clients/sioucs/overrides.json` sauf accord de l'utilisateur.
