# Lot 2 — Ergonomie, esthétique et recherche — Plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rendre le portail généré agréable et professionnel (accueil hybride recherche + tuiles, listes en tableaux, fiche « dossier », thème CSS) et ajouter une recherche par nom ou numéro sur toutes les tables.

**Architecture:** Le métamodèle gagne `listColumns`, `searchColumns` et `badge` (défauts calculés par `Detector`, corrigeables par `overrides.json`). L'API renvoie des listes à colonnes, un badge de fiche, des comptes par objet et un nouveau `GET /api/v1/recherche` fondé sur du SQL généré (normalisation casse/accents par `translate`, requêtes parallèles avec délai). La bibliothèque `engine-ui` est réécrite autour d'un routeur par hash étendu, de composants `DataTable`/`SearchBox`/`DossierFiche` et d'une feuille `styles.css` à variables CSS. Une commande CLI `index-script` écrit le script d'index recommandés pour le DBA.

**Tech Stack:** Java 21, Spring Boot 4 (Jackson 3 `tools.jackson`), JdbcTemplate, picocli, Testcontainers (postgres:16) ; React 19 + TypeScript, Vite, Vitest + Testing Library ; CSS natif.

**Spec:** `docs/superpowers/specs/2026-11-27-lot2-ergonomie-recherche-design.md` (maquettes : `docs/superpowers/specs/maquettes-lot2/`). Conception générale : `docs/superpowers/specs/2026-11-17-generateur-portail-historique-design.md`. Commandes et règles : `CLAUDE.md`.

## Global Constraints

- Tout identifiant SQL vient du métamodèle et est quoté (`SqlBuilder.quote`) ; toute valeur (y compris un terme de recherche) est un paramètre lié.
- L'outil n'écrit jamais dans la base cliente : ni index, ni colonne, ni extension. `index-script` écrit un fichier, ne l'exécute pas.
- Table inconnue, ligne absente, lien inconnu → 404 `{"message":"Élément introuvable"}`, jamais 500. Recherche avec `q` trop court (< 2 caractères après `trim`) → 400 `{"message": "Saisissez au moins 2 caractères."}`.
- Pagination : défaut 20, max 100 (comportement existant `clampSize`). Résultats de recherche : `parType` défaut 5, max 20.
- Textes d'interface en français. Libellés : override > commentaire > humanisé (inchangé).
- Normalisation de recherche, identique en SQL et en Java : `lower(translate(x, 'ÀÂÄÉÈÊËÎÏÔÖÙÛÜÇàâäéèêëîïôöùûüç', 'AAAEEEEIIOOUUUCaaaeeeeiioouuuc'))`. Échappement LIKE de `\`, `%`, `_` par `\`, avec `ESCAPE '\'`.
- Aucune page ni recherche > 2 s sur la démo à 10 000 personnes. Délai par table pendant une recherche : 1 500 ms, au-delà le groupe est `incomplete: true`.
- `metamodel.json` est régénéré : pas de compatibilité avec l'ancien format. Les 18 appels existants à `new MetaTable(5 args)` restent valides grâce à un constructeur secondaire.
- `engine-ui` : aucune nouvelle dépendance d'exécution. Classes CSS préfixées `pg-`, thème par variables `--pg-*` déclarées sur `.pg-app`.
- Pas de Maven en parallèle sur un même module (collision observée au lot 1). Windows/Git Bash : `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.9-hotspot"` avant Maven ; Docker doit tourner.

## Review Focus

1. **Termes avec caractères spéciaux** (`%`, `_`, `'`, `\`, guillemets) : aucune erreur SQL, aucun effet joker — test `searchEscapesLikeWildcards` (Task 3).
2. **Recherche sur un numéro** (« 12 ») contre des clés numériques : égalité exacte, pas de « contient » qui renverrait des milliers d'identifiants — test `numericSearchColumnUsesEquality` (Task 3).
3. **Accents et casse** (« héloïse » / « HELOISE ») trouvés dans les deux sens — test `searchIgnoresCaseAndAccents` (Task 3).
4. **Fiche sans aucun objet lié ou avec uniquement des relations vides** : pas de section vide, ligne « Sans élément » correcte, pas de requête inutile — test `DossierFiche` « relations toutes vides » (Task 7).
5. **Table sans clé primaire ou sans colonne de recherche** dans la recherche et dans les tuiles : listée, jamais ouvrable, jamais d'erreur — tests `searchSkipsTablesWithoutSearchColumns` (Task 4) et `Home` « table non ouvrable » (Task 6).

---

### Task 1: Métamodèle — colonnes de liste, colonnes de recherche, badge

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/model/MetaBadge.java`
- Modify: `engine/engine-core/src/main/java/fr/portailgen/core/model/MetaTable.java`
- Modify: `engine/engine-core/src/main/java/fr/portailgen/core/detect/Detector.java` (`toMeta`)
- Modify: `engine/engine-core/src/main/java/fr/portailgen/core/overrides/Overrides.java` (`TableOverride`)
- Modify: `engine/engine-core/src/main/java/fr/portailgen/core/overrides/OverridesMerger.java` (`applyTable`)
- Modify: `clients/demo/overrides.json`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/detect/DetectorTest.java`, `.../overrides/OverridesMergerTest.java`, `.../model/MetaModelJsonTest.java`

**Interfaces:**
- Produces:
  - `public record MetaBadge(String column, String text)` — `text` contient `{value}`.
  - `public record MetaTable(String name, String label, List<MetaColumn> columns, List<String> primaryKey, List<String> displayColumns, List<String> listColumns, List<String> searchColumns, MetaBadge badge)` ; constructeur compact : listes `null` → `List.of()` ; constructeur secondaire à 5 arguments `(name, label, columns, primaryKey, displayColumns)` qui pose `listColumns = displayColumns`, `searchColumns = List.of()`, `badge = null`.
  - `Overrides.TableOverride(String label, List<String> displayColumns, Map<String, ColumnOverride> columns, List<String> listColumns, List<String> searchColumns, MetaBadge badge)` (null = non corrigé ; `searchColumns: []` = table exclue de la recherche).
  - `Detector` package-private statics `static List<String> defaultListColumns(MetaTable t, Set<String> linkCols)` et `static List<String> defaultSearchColumns(MetaTable t)`.

- [ ] **Step 1: Write the failing tests**

`DetectorTest` (sur le DDL de démo `../../clients/demo/ddl/historique_assurance_vie.sql`, comme les tests existants) :
```java
@Test void defaultListColumnsStartWithDisplayAndSkipLinkAndTechnicalKey() {
  MetaTable p = demo().table("PERSONNE").orElseThrow();
  assertThat(p.listColumns()).containsExactly("NOM", "PRENOM", "DT_NAISS", "DT_DECES");
  // ID_PERSONNE : clé numérique technique exclue car une colonne d'affichage existe ;
  // CONJOINT_R_PERSONNE : colonne de lien exclue.
}
@Test void defaultListColumnsCappedAtSix() { /* table synthétique à 10 colonnes STRING → 6 colonnes au plus, 5 si display < 5 */ }
@Test void defaultSearchColumnsArePkDisplayAndNamedTextColumns() {
  assertThat(demo().table("PERSONNE").orElseThrow().searchColumns()).containsExactly("ID_PERSONNE", "NOM", "PRENOM");
  assertThat(demo().table("CONTRAT").orElseThrow().searchColumns()).contains("NUM_CTR");
  assertThat(demo().table("JOURNAL_EDITION").orElseThrow().searchColumns()).doesNotContain("DT_EDITION");
}
```
`OverridesMergerTest` :
```java
@Test void overridesListSearchColumnsAndBadge() { /* TableOverride(listColumns=[NOM], searchColumns=[], badge=MetaBadge("DT_DECES","Décédé le {value}")) → appliqués tels quels */ }
@Test void unknownColumnsInListSearchOrBadgeAreIgnoredWithWarning() { /* colonne "XX" → valeur détectée conservée + avertissement contenant « XX » */ }
@Test void unknownKeyInTableOverrideIsRejected() { /* {"tables":{"PERSONNE":{"listColums":[]}}} → exception (FAIL_ON_UNKNOWN_PROPERTIES) */ }
```
`MetaModelJsonTest` : aller-retour JSON d'une table avec `listColumns`, `searchColumns`, `badge` → égalité.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./mvnw -pl engine/engine-core -am test -Dtest='DetectorTest,OverridesMergerTest,MetaModelJsonTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL (compilation : `listColumns()` / `MetaBadge` inexistants).

- [ ] **Step 3: Implement**

- `MetaBadge`, `MetaTable` (constructeur compact + secondaire).
- `Detector.toMeta` construit la table puis la complète avec `defaultListColumns` et `defaultSearchColumns`.
  - **Liste** : d'abord `displayColumns` ; puis, dans l'ordre des colonnes, les colonnes non masquées qui ne sont ni dans `linkCols`, ni (clé primaire de type `INTEGER` alors que `displayColumns` ne se réduit pas à la clé) ; on complète jusqu'à 5 ; jamais plus de 6 au total.
  - **Recherche** : colonnes de clé primaire, puis `displayColumns` de type `STRING`/`TEXT`, puis colonnes `STRING`/`TEXT` dont le nom découpé sur `_` contient un segment `NOM`, `PRENOM`, `NUM`, `REF` ou `LIB` ; sans doublon, ordre de première apparition.
  - `badge` : toujours `null`.
- `OverridesMerger.applyTable` : pour `listColumns`, `searchColumns` et `badge.column`, même règle que `displayColumns` (toutes les colonnes connues → appliqué, sinon valeur détectée + avertissement `Correction ignorée : … « T » : [XX].`).
- `clients/demo/overrides.json` : ajouter sous `PERSONNE` `"badge": { "column": "DT_DECES", "text": "Décédé le {value}" }`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./mvnw -pl engine/engine-core -am test`
Expected: PASS (tous les tests du module, y compris les existants).

- [ ] **Step 5: Commit**

```bash
git add engine/engine-core clients/demo/overrides.json
git commit -m "feat(core): colonnes de liste, colonnes de recherche et badge dans le métamodèle"
```

---

### Task 2: CLI `index-script` — index recommandés pour le DBA

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/index/IndexScriptWriter.java`
- Create: `engine/engine-cli/src/main/java/fr/portailgen/cli/IndexScriptCommand.java`
- Modify: `engine/engine-cli/src/main/java/fr/portailgen/cli/PortailCli.java` (ajout au `subcommands`)
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/search/SearchNormalizer.java` (partagé avec Task 3)
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/index/IndexScriptWriterTest.java`, `engine/engine-cli/src/test/java/fr/portailgen/cli/IndexScriptCommandTest.java`

**Interfaces:**
- Consumes: `MetaTable.searchColumns()` (Task 1).
- Produces:
  - `public final class SearchNormalizer` : `public static final String FROM = "ÀÂÄÉÈÊËÎÏÔÖÙÛÜÇàâäéèêëîïôöùûüç"`, `public static final String TO = "AAAEEEEIIOOUUUCaaaeeeeiioouuuc"`, `public static String normalize(String s)` (translate puis `toLowerCase(Locale.ROOT)`), `public static String sqlExpr(String quotedColumn)` → `lower(translate(<col>, '<FROM>', '<TO>'))`, `public static String escapeLike(String s)`.
  - `public final class IndexScriptWriter` : `public String write(MetaModel model, String schema)` (schema nullable).
  - Commande `portail-cli index-script --metamodel <fichier> --out <fichier.sql> [--schema <s>]` ; code 2 si le métamodèle est illisible.

- [ ] **Step 1: Write the failing tests**

```java
@Test void normalizeMatchesSqlMapping() { assertThat(SearchNormalizer.normalize("Héloïse ÇA")).isEqualTo("heloise ca"); }
@Test void escapeLikeEscapesWildcards() { assertThat(SearchNormalizer.escapeLike("50%_a\\b")).isEqualTo("50\\%\\_a\\\\b"); }
@Test void scriptHasLinkIndexesAndTrigramIndexes() {
  String sql = new IndexScriptWriter().write(demoModel(), null);
  assertThat(sql).contains("CREATE EXTENSION IF NOT EXISTS pg_trgm;");
  assertThat(sql).contains("CREATE INDEX IF NOT EXISTS \"ix_CONTRAT_ASSURE_R_PERSONNE\" ON \"CONTRAT\" (\"ASSURE_R_PERSONNE\");");
  assertThat(sql).contains("USING gin (lower(translate(\"NOM\"");          // trigramme sur colonne texte de recherche
  assertThat(sql).doesNotContain("gin (lower(translate(\"ID_PERSONNE\"");  // pas de trigramme sur colonne numérique
  assertThat(sql).startsWith("-- Script à remettre au DBA");                // jamais exécuté par l'outil
}
@Test void schemaQualifiesTables() { assertThat(new IndexScriptWriter().write(demoModel(), "histo")).contains("ON \"histo\".\"CONTRAT\""); }
```
`IndexScriptCommandTest` : exécute `PortailCli.execute(["index-script","--metamodel",<tmp>,"--out",<tmp.sql>])` → code 0 et fichier non vide ; métamodèle absent → code 2.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./mvnw -pl engine/engine-cli -am test -Dtest='IndexScriptWriterTest,IndexScriptCommandTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL (classes absentes).

- [ ] **Step 3: Implement**

Script : en-tête de commentaires (rôle, « jamais exécuté par portailgen », date de génération non incluse pour rester déterministe), puis une section « Liens » (un index B-tree par lien, sur ses `fromColumns`, nom `ix_<TABLE>_<COL1>_<COL2>` tronqué à 63 caractères, sauf si les colonnes forment un préfixe de la clé primaire), puis une section « Recherche » (`CREATE EXTENSION IF NOT EXISTS pg_trgm;` puis un index `USING gin (<sqlExpr> gin_trgm_ops)` par colonne de recherche de type `STRING`/`TEXT`, nom `ix_<TABLE>_<COL>_trgm`). Une ligne de commentaire avant chaque index explique sa raison.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./mvnw -pl engine/engine-cli -am test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add engine/engine-core engine/engine-cli
git commit -m "feat(cli): index-script, script d'index recommandés pour le DBA"
```

---

### Task 3: API — listes à colonnes, filtre `q`, badge, comptes par objet

**Files:**
- Create: `engine/engine-api/src/main/java/fr/portailgen/api/dto/ColumnInfo.java`, `dto/Cell.java`, `dto/TablePage.java`, `dto/BadgeValue.java`
- Modify: `dto/RowSummary.java`, `dto/RowDetail.java`, `dto/ObjectSummary.java`
- Modify: `engine/engine-api/src/main/java/fr/portailgen/api/SqlBuilder.java`, `RowRepository.java`, `ObjetsController.java`
- Test: `engine/engine-api/src/test/java/fr/portailgen/api/SqlBuilderTest.java`, `RowRepositoryTest.java`, `ObjetsControllerTest.java`

**Interfaces:**
- Consumes: `MetaTable.listColumns()/searchColumns()/badge()` (Task 1), `SearchNormalizer` (Task 2).
- Produces:
  - `record ColumnInfo(String name, String label, String type)` ; `record Cell(Object value, LinkRef link)` ; `record RowSummary(String id, String display, List<Cell> values)` ; `record TablePage(List<ColumnInfo> columns, List<RowSummary> items, int page, int size, long total)` ; `record BadgeValue(String text, Object value, String type)` (le texte garde `{value}` ; l'UI substitue la valeur formatée) ; `RowDetail(..., List<FieldValue> fields, BadgeValue badge)` ; `ObjectSummary(String name, String label, boolean central, boolean openable, long count)`.
  - `SqlBuilder` : `public record SearchClause(String sql, List<Object> params)` (fragment `(...) AND (...)` et ses valeurs liées) ; `public SearchClause searchClause(MetaTable t, List<String> rawTerms, String rawQuery)` ; `public Query selectSearchPage(MetaTable t, SearchClause c)` (ordonné par rang puis clé primaire, `LIMIT ? OFFSET ?`) ; `public Query countSearch(MetaTable t, SearchClause c)`. `selectedColumns(t)` inclut aussi `listColumns`, `searchColumns` et `badge.column`.
  - `RowRepository` : `public Page<Map<String,Object>> search(String table, List<String> terms, int page, int size)` (terms non normalisés ; la méthode normalise) ; `public long countAll(String table)`.
  - `GET /api/v1/objets` → `List<ObjectSummary>` triée (central d'abord, puis libellé), `count` mis en cache (`ConcurrentHashMap`, calcul au premier appel).
  - `GET /api/v1/objets/{table}?page&size&q` et `GET /api/v1/objets/{table}/{id}/relations/{linkId}?page&size` → `TablePage`.

Sémantique de `searchClause` (spec §5) : chaque terme normalisé doit correspondre à au moins une colonne de recherche ; colonne `STRING`/`TEXT` → `sqlExpr(col) LIKE ? ESCAPE '\'` avec `%terme%` ; autre type → `CAST(col AS TEXT) = ?` avec le terme brut (égalité). Rang (dans `selectSearchPage`) calculé sur la saisie complète normalisée : 0 si une colonne texte est égale, 1 si elle commence par, 2 sinon.

- [ ] **Step 1: Write the failing tests**

`SqlBuilderTest` :
```java
@Test void searchClauseQuotesColumnsAndBindsTerms() { /* SQL contient lower(translate("NOM", ...)) LIKE ? ESCAPE '\' ; params = ["%dupont%", ...] ; aucun terme dans le SQL */ }
@Test void numericSearchColumnUsesEquality() { /* ID_PERSONNE : CAST("ID_PERSONNE" AS TEXT) = ? avec param "12" */ }
```
`RowRepositoryTest` (Testcontainers, base de démo semée comme aujourd'hui, + 3 lignes insérées : `DUPONT Jean`, `Héloïse MARTIN`, `100%_TEST`) :
```java
@Test void searchMultiTermsMatchesAcrossColumns()   { /* "dupont jean" → la ligne DUPONT Jean */ }
@Test void searchIgnoresCaseAndAccents()            { /* "HELOISE" et "héloïse" → Héloïse MARTIN */ }
@Test void searchEscapesLikeWildcards()             { /* "100%_" → seule 100%_TEST ; "%" seul → aucune ligne autre que celles contenant % ; pas d'exception */ }
@Test void searchRanksExactThenPrefixThenContains() { /* ordre vérifié sur 3 lignes construites */ }
```
`ObjetsControllerTest` (MockMvc) :
```java
@Test void listReturnsColumnsAndAlignedValues() { /* $.columns[0].name == "NOM", $.items[0].values.length == $.columns.length */ }
@Test void listFiltersWithQ()                   { /* /objets/PERSONNE?q=dupont → total ≥ 1, tous les NOM contiennent DUPONT */ }
@Test void childrenReturnTablePage()            { /* relations/{linkId}?size=5 → $.columns présent, items ≤ 5 */ }
@Test void ficheHasBadgeWhenValueNotNull()      { /* personne décédée → $.badge.text == "Décédé le {value}", $.badge.type == "DATE" ; vivante → $.badge == null */ }
@Test void objectsHaveCountsCentralFirst()      { /* $[0].central == true ; $[0].count == nombre de personnes semées par le test */ }
@Test void unknownTableWithQIs404()             { /* /objets/NOPE?q=x → 404 */ }
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./mvnw -pl engine/engine-api -am test -Dtest='SqlBuilderTest,RowRepositoryTest,ObjetsControllerTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL.

- [ ] **Step 3: Implement** selon les interfaces ci-dessus. Les cellules d'une colonne de liste qui est la première colonne d'un lien sortant portent `link` (même logique que `linkTarget` de la fiche, à factoriser plutôt que dupliquer). `q` vide ou absent → liste non filtrée ; `q` non vide d'1 caractère → liste non filtrée aussi (le minimum de 2 caractères ne s'applique qu'à `/recherche`) ; table sans `searchColumns` et `q` présent → page vide.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./mvnw -pl engine/engine-api -am test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add engine/engine-api
git commit -m "feat(api): listes à colonnes, filtre de recherche, badge de fiche, comptes par objet"
```

---

### Task 4: API — `GET /api/v1/recherche`

**Files:**
- Create: `engine/engine-api/src/main/java/fr/portailgen/api/RechercheController.java`, `SearchService.java`, `dto/SearchResponse.java`, `dto/SearchGroup.java`
- Modify: `engine/engine-api/src/main/java/fr/portailgen/api/PortailAutoConfiguration.java`
- Test: `engine/engine-api/src/test/java/fr/portailgen/api/RechercheControllerTest.java`

**Interfaces:**
- Consumes: `RowRepository.search` (Task 3), `TablePage`/`RowSummary` (Task 3).
- Produces:
  - `record SearchGroup(String table, String label, long total, boolean incomplete, List<ColumnInfo> columns, List<RowSummary> items)` ; `record SearchResponse(String q, List<SearchGroup> groups, LinkRef direct)`.
  - `SearchService(MetaModel model, RowRepository repo, Duration perTableTimeout)` ; `public SearchResponse search(String q, int perType)` ; exécution parallèle sur un `ExecutorService` borné à 4 threads, attente par table bornée à `perTableTimeout` (1 500 ms), dépassement → groupe `incomplete=true, total=0, items=[]` et `Future.cancel(true)`.
  - Bean `SearchService` + `RechercheController` (`@RequestMapping("/api/v1/recherche")`, `@GetMapping` avec `q`, `parType` défaut 5, max 20) déclarés dans `PortailAutoConfiguration`.
  - Groupes : seulement les tables avec `total > 0` ou `incomplete`, triés central d'abord puis par libellé. Tables sans `searchColumns` non interrogées.
  - `direct` : si aucun groupe incomplet et une seule ligne au total (ouvrable) → cette ligne ; sinon si exactement une ligne de l'ensemble des groupes a une clé primaire **à une seule colonne** dont la valeur normalisée égale la saisie normalisée → cette ligne ; sinon `null`.

- [ ] **Step 1: Write the failing tests** (`RechercheControllerTest`, MockMvc + Testcontainers, même amorçage que `ObjetsControllerTest`)

```java
@Test void groupsByTypeCentralFirst()            { /* q=dupont → $.groups[0].table == "PERSONNE", items ≤ 5, $.groups[*].columns non vide */ }
@Test void directOnUniqueResult()                { /* q=<nom unique inséré> → $.direct.table == "PERSONNE" */ }
@Test void directOnExactSingleColumnKey()        { /* q=<NUM_CTR existant> → $.direct.table == "CONTRAT" même si BENEFICIAIRE (clé composite) matche aussi */ }
@Test void noDirectForCompositeKeyOnly()         { /* résultat unique sur BENEFICIAIRE seul via numéro → direct renseigné seulement si unique au total, jamais par la règle clé exacte */ }
@Test void tooShortQueryIs400()                  { /* q=" a " → 400, $.message == "Saisissez au moins 2 caractères." */ }
@Test void searchSkipsTablesWithoutSearchColumns() { /* modèle avec JOURNAL_EDITION.searchColumns=[] → aucun groupe JOURNAL_EDITION, pas d'erreur */ }
@Test void timeoutMarksGroupIncomplete()         { /* SearchService avec perTableTimeout=1 ms → au moins un groupe incomplete, réponse 200 */ }
@Test void parTypeIsClamped()                    { /* parType=500 → items ≤ 20 */ }
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./mvnw -pl engine/engine-api -am test -Dtest=RechercheControllerTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL.

- [ ] **Step 3: Implement** selon les interfaces.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./mvnw -pl engine/engine-api -am test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add engine/engine-api
git commit -m "feat(api): recherche multi-objets avec ouverture directe"
```

---

### Task 5: UI — fondations : client API, routeur, thème, tableau, en-tête

**Files:**
- Create: `engine/engine-ui/src/styles.css`, `router.ts`, `DataTable.tsx`, `Pager.tsx`, `SearchBox.tsx`, `Header.tsx`, `Highlight.tsx`, `useDelayed.ts`, `Status.tsx`
- Modify: `engine/engine-ui/src/api.ts`, `format.ts`, `index.ts`, `package.json` (`exports["./styles.css"] = "./src/styles.css"`)
- Test: `engine/engine-ui/src/router.test.ts`, `DataTable.test.tsx`, `SearchBox.test.tsx`, `format.test.ts`

**Interfaces:**
- Consumes: formes JSON des Tasks 3-4.
- Produces (`api.ts`) : types `ColumnInfo`, `Cell`, `RowSummary {id, display, values: Cell[]}`, `TablePage`, `ObjetInfo` (+ `count`), `BadgeValue`, `FicheData` (+ `badge: BadgeValue | null`), `SearchGroup`, `SearchResponse` ; `class BadRequestError extends Error` (400, message serveur) ; `Api` :
  `objets()`, `page(table, page, q?)`, `fiche(table, id)`, `relations(table, id)`, `children(table, id, linkId, page, size = PAGE_SIZE)`, `search(q)`.
- `router.ts` : `type Route = {kind:'home'} | {kind:'search'; q:string} | {kind:'table'; table:string; q?:string} | {kind:'fiche'; table:string; id:string} | {kind:'related'; table:string; id:string; linkId:string}` ; `parseHash(hash: string): Route` ; `toHash(r: Route): string` ; `useRoute(): Route` ; `navigate(r: Route): void`. Hashes : `#/`, `#/recherche?q=…`, `#/t/{table}[?q=…]`, `#/o/{table}/{id}`, `#/o/{table}/{id}/r/{linkId}` (segments `encodeURIComponent`).
- `format.ts` : `formatValue` inchangé + `formatBadge(b: BadgeValue): string` (remplace `{value}` par `formatValue({type, value})`) + `formatCount(n: number): string` (`10 000`, `412 k` au-delà de 100 000 : arrondi au millier, suffixe « k »).
- `DataTable({ columns, rows, table, openable, onOpen, highlight?: string[] })` : `<table className="pg-table">` sémantique (`<th scope="col">`), première cellule cliquable (bouton `pg-link`) si `openable && row.id`, cellules avec `link` cliquables, valeurs passées par `formatValue`, `Highlight` sur le texte si `highlight`.
- `Pager({ page, size, total, onPage })` : « 1–20 sur 10 000 », Précédent/Suivant, numéros (première, courante ±2, dernière, ellipses).
- `SearchBox({ initial?, big?, autoFocus?, onSubmit(q) })` : `<form role="search">`, champ `type="search"` libellé « Rechercher un nom, un n° de contrat… », bouton « Rechercher ».
- `Header({ title, logoUrl?, onHome, onSearch, initialQuery? })`.
- `useDelayed(active: boolean, ms = 200): boolean` ; `Status` : composants `Loading` (rendu seulement après 200 ms), `Empty`, `ErrorMessage`.
- `styles.css` : variables sur `.pg-app` — `--pg-primary:#12a594; --pg-primary-strong:#0b7a6d; --pg-primary-soft:#e9f7f5; --pg-header-bg:#0f1e3a; --pg-bg:#f6f8fc; --pg-surface:#fff; --pg-text:#1c2433; --pg-muted:#5d6a80; --pg-border:#dfe4ee; --pg-danger-soft:#fde8e8; --pg-danger:#b42318; --pg-radius:10px; --pg-font:"Segoe UI",system-ui,-apple-system,sans-serif;` ; styles des maquettes ; `:focus-visible` marqué ; `@media print` masque `.pg-header`, `.pg-breadcrumb`, `.pg-more`.

- [ ] **Step 1: Write the failing tests**

```ts
test('parseHash/toHash aller-retour pour chaque route', () => { /* 5 routes, dont table "A/B" et id avec "=" */ });
test('hash inconnu ou mal encodé → home', () => { expect(parseHash('#/o/%E0%A4%A')).toEqual({ kind: 'home' }); });
test('formatBadge substitue la date formatée', () => {
  expect(formatBadge({ text: 'Décédé le {value}', value: '2019-06-11', type: 'DATE' })).toBe('Décédé le 11/06/2019');
});
test('formatCount', () => { expect(formatCount(412345)).toBe('412 k'); expect(formatCount(10000)).toBe('10 000'); });
test('DataTable : en-têtes, cellule-lien, ligne non ouvrable', () => { /* th scope=col ; clic première cellule → onOpen(table,id) ; id null → pas de bouton */ });
test('DataTable surligne les termes', () => { /* highlight ["dup"] → <mark>DUP</mark>ONT (insensible casse/accents) */ });
test('Pager affiche "1–20 sur 10 000" et désactive Précédent en page 0', () => {});
test('SearchBox soumet la saisie trimée et ignore une saisie vide', () => {});
```
(`formatCount` utilise `Intl.NumberFormat('fr-FR')` : l'espace produit est l'espace fine insécable U+202F ; le test l'écrit explicitement.)

- [ ] **Step 2: Run tests to verify they fail**

Run: `npm test -w engine/engine-ui`
Expected: FAIL (modules absents).

- [ ] **Step 3: Implement** selon les interfaces.

- [ ] **Step 4: Run tests to verify they pass**

Run: `npm test -w engine/engine-ui && npm run build -w engine/engine-ui`
Expected: PASS, build sans erreur TypeScript.

- [ ] **Step 5: Commit**

```bash
git add engine/engine-ui
git commit -m "feat(ui): client API, routeur, thème CSS, tableau, pagination et recherche"
```

---

### Task 6: UI — accueil, résultats de recherche, liste d'un type d'objet

**Files:**
- Create: `engine/engine-ui/src/Home.tsx`, `SearchResults.tsx`, `TableView.tsx`
- Modify: `engine/engine-ui/src/PortailApp.tsx` (coquille : `Header` sauf à l'accueil, fil d'Ariane, aiguillage des routes)
- Delete: `engine/engine-ui/src/ObjectList.tsx`, `ObjectList.test.tsx` (remplacés par `TableView`/`DataTable`)
- Test: `engine/engine-ui/src/Home.test.tsx`, `SearchResults.test.tsx`, `TableView.test.tsx`, `PortailApp.test.tsx` (réécrit)

**Interfaces:**
- Consumes: Task 5.
- Produces: `PortailAppProps { apiBaseUrl: string; title?: string /* défaut « Portail historique » */; logoUrl?: string }`.
  - `Home` : titre, `SearchBox big autoFocus`, grille `pg-tiles` (une tuile par `ObjetInfo`, libellé + `formatCount(count)`, central en premier, clic → `#/t/{table}`).
  - `SearchResults({ api, q, onOpen })` : appelle `api.search(q)` ; si `direct` → `navigate` vers la fiche **en remplaçant** l'entrée d'historique (`location.replace`) ; sinon un bloc par groupe (`DataTable` avec `highlight` = termes, « Voir les N résultats » → `#/t/{table}?q=…` si `total > items.length`, mention « Recherche incomplète pour ce type » si `incomplete`) ; aucun groupe → « Aucun résultat pour « q » » ; 400 → message du serveur.
  - `TableView({ api, table, q?, onOpen })` : titre (libellé du type, + « — résultats pour « q » »), `DataTable` + `Pager`, `openable` issu de `objets()`.

- [ ] **Step 1: Write the failing tests** (API simulée comme dans les tests existants, `testUtils.ts`)

```ts
test('Home : tuiles avec comptes, central en premier, clic → liste', () => {});
test('Home : table non ouvrable a une tuile, sa liste ne propose pas d’ouverture', () => {});
test('Home : soumettre la recherche navigue vers #/recherche?q=dupont', () => {});
test('SearchResults : groupes, surlignage, "Voir les 12 résultats"', () => {});
test('SearchResults : direct → remplace l’historique par la fiche', () => {});
test('SearchResults : aucun résultat et groupe incomplet', () => {});
test('TableView : pagination et filtre q', () => {});
test('PortailApp : en-tête absent à l’accueil, présent ailleurs ; titre personnalisé', () => {});
```

- [ ] **Step 2: Run tests to verify they fail** — `npm test -w engine/engine-ui` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run tests to verify they pass** — `npm test -w engine/engine-ui && npm run build -w engine/engine-ui` → PASS.
- [ ] **Step 5: Commit**

```bash
git add -A engine/engine-ui
git commit -m "feat(ui): accueil recherche + tuiles, résultats groupés, listes en tableaux"
```

---

### Task 7: UI — fiche « dossier » et « Voir tout »

**Files:**
- Create: `engine/engine-ui/src/DossierFiche.tsx`, `RelatedView.tsx`
- Modify: `engine/engine-ui/src/PortailApp.tsx` (routes `fiche` et `related`, fil d'Ariane alimenté par la fiche comme au lot 1)
- Delete: `engine/engine-ui/src/Fiche.tsx`, `Relations.tsx` et leurs tests (remplacés)
- Test: `engine/engine-ui/src/DossierFiche.test.tsx`, `RelatedView.test.tsx`

**Interfaces:**
- Consumes: Task 5 (`api.fiche`, `api.relations`, `api.children(…, size)`, `DataTable`, `formatBadge`).
- Produces:
  - `DossierFiche({ api, table, id, onOpen, onLoaded? })` : bandeau `pg-dossier-head` (libellé du type, titre `display`, badge `pg-badge` si `fiche.badge`, champs sur deux colonnes, champs-liens cliquables) ; puis une section `pg-section` par relation `CHILDREN` avec `count > 0`, ordre : `kind === 'COMPOSITION'` d'abord, puis libellé ; chaque section charge `api.children(table, id, linkId, 0, 5)` et affiche titre + compteur + `DataTable` + lien `pg-more` « Voir les N » (si `count > 5`) vers `#/o/{table}/{id}/r/{linkId}` ; relations enfants à `count === 0` listées sur une ligne `pg-empty-relations` « Sans élément : A, B » ; aucune section ni ligne si aucune relation enfant. Les relations `PARENT` ne produisent pas de section. 404 → « Élément introuvable » + bouton « Retour à l’accueil ».
  - `RelatedView({ api, table, id, linkId, onOpen })` : titre « {libellé de la relation} — {display du parent} », `DataTable` + `Pager` complets.

- [ ] **Step 1: Write the failing tests**

```ts
test('bandeau : type, titre, badge formaté, champ-lien cliquable', () => {});
test('sections : compositions d’abord, 5 lignes, "Voir les 37"', () => {});
test('relations toutes vides : pas de section, ligne "Sans élément : Adresses, Journal d’édition", aucun appel children', () => {});
test('aucune relation enfant : ni section ni ligne Sans élément', () => {});
test('404 : message et retour à l’accueil', () => {});
test('RelatedView : pagination complète et titre', () => {});
```

- [ ] **Step 2: Run tests to verify they fail** — `npm test -w engine/engine-ui` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run tests to verify they pass** — `npm test -w engine/engine-ui && npm run build -w engine/engine-ui` → PASS.
- [ ] **Step 5: Commit**

```bash
git add -A engine/engine-ui
git commit -m "feat(ui): fiche dossier avec sections d'objets liés et vue complète"
```

---

### Task 8: Démo, vérification visuelle, performance, documentation

**Files:**
- Modify: `clients/demo/frontend/src/main.tsx` (import `@portailgen/engine-ui/styles.css`, `title="Historique assurance vie"`), `clients/demo/frontend/index.html` (titre de page)
- Modify: `CLAUDE.md` (commande `index-script`, routes et composants UI, `styles.css` et variables de thème, nouvelles clés d'`overrides.json`, endpoint `/recherche`, hors-lot mis à jour : la recherche n'en fait plus partie)
- Modify: `README.md` (feuille de route : cocher recherche ; section personnalisation du thème)
- Create: `docs/superpowers/plans/lot2-captures/*.png` (captures de vérification)

**Interfaces:**
- Consumes: tout ce qui précède.

- [ ] **Step 1: Lancer la démo de bout en bout** (commandes du `CLAUDE.md` : Docker, `analyse` pour régénérer `metamodel.json`, `install`, backend, frontend). Vérifier `curl -s localhost:5173/api/v1/objets` → 200 avec `count`.

- [ ] **Step 2: Captures headless** de chaque écran, en 1440×900, avec Chrome :
`"/c/Program Files/Google/Chrome/Application/chrome.exe" --headless=new --disable-gpu --hide-scrollbars --window-size=1440,900 --virtual-time-budget=5000 --screenshot=<fichier.png> "http://localhost:5173/<hash>"`
Écrans : accueil ; `#/recherche?q=dupont` ; `#/recherche?q=xyzxyz` (aucun résultat) ; `#/t/PERSONNE` ; `#/t/JOURNAL_EDITION` (non ouvrable) ; fiche d'une personne décédée avec contrats ; fiche d'un contrat (sections bénéficiaires/versements) ; vue « Voir tout » des versements ; fiche inexistante (404) ; un numéro de contrat exact (ouverture directe). Relire chaque image ; corriger tout défaut visuel (débordement, alignement, contraste, texte tronqué) dans `styles.css` ou les composants, puis recapturer.

- [ ] **Step 3: Mesures de performance** sur la démo à 10 000 personnes : `curl -s -o /dev/null -w "%{time_total}"` sur `/objets`, `/objets/PERSONNE`, `/objets/PERSONNE?q=dupont`, `/recherche?q=dupont`, `/recherche?q=<NUM_CTR>`, une fiche et ses relations, `/relations/{linkId}?size=5`. Chaque mesure < 2 s ; consigner les valeurs dans le rapport de tâche.

- [ ] **Step 4: Suite complète**

Run: `./mvnw verify && npm test -w engine/engine-ui && npm run build -w engine/engine-ui && npm run build -w clients/demo/frontend`
Expected: tout vert.

- [ ] **Step 5: Commit**

```bash
git add clients/demo CLAUDE.md README.md docs/superpowers/plans/lot2-captures
git commit -m "feat(demo): portail habillé, vérification visuelle et documentation du lot 2"
```
