# Lot 3 — Portail généré depuis le MCD SIOUCS Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Générer et jouer un portail de démonstration SIOUCS à partir du MCD NatStar (`analyse --mcd`), avec raccourcis à travers une table intermédiaire et données de démo crédibles.

**Architecture:** Un lecteur `McdReader` produit le `RawSchema` existant (la détection, le métamodèle, l'API et l'UI ne changent pas pour la lecture). `overrides.json` gagne trois réglages — `shortcuts`, `columns.<C>.fake|fakeValues`, `tables.<T>.seed` — recopiés dans le métamodèle par `OverridesMerger` : `MetaModel.shortcuts` (lu par l'API et l'UI) et `MetaModel.seedHints` (lu par `seed`). Un projet client `clients/sioucs/` câble le tout.

**Tech Stack:** Java 21, Spring Boot 4 (Jackson 3 `tools.jackson`), JdbcTemplate, picocli, JUnit 5 + Testcontainers postgres:16, React 19 + TS, Vite, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-01-lot3-mcd-sioucs-design.md` (lire en entier avant toute tâche ; elle fait foi sur ce plan).

## Global Constraints

- Tout identifiant SQL vient du métamodèle et est quoté ; toute valeur est un paramètre lié.
- Lecture seule à l'exécution ; seul `seed` écrit, et seulement dans une base de démo.
- Pagination systématique (défaut 20, max 100) ; aucune page ni recherche > 2 s sur la démo à 10 000 personnes.
- Textes d'interface et messages d'avertissement en français.
- **Confidentialité** : ne jamais copier dans le dépôt, un test ou un fixture le contenu de `Doc de travail/` (MCD réel, Excel, transcription). Les tests utilisent un MCD synthétique inventé. Les noms de tables/colonnes SIOUCS peuvent apparaître dans `clients/sioucs/`, la doc et les captures (données fictives uniquement). Aucune valeur de l'extraction Excel (codes utilisateurs, identifiants) ne doit être réutilisée.
- Non-régression : `./mvnw verify` et `npm test -w engine/engine-ui` verts à chaque tâche ; `clients/demo` fonctionne à l'identique, un `metamodel.json` sans `shortcuts`/`seedHints` reste lisible.
- Windows / Git Bash : `export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.13.9-hotspot"` avant Maven ; Docker Desktop doit tourner (Testcontainers).
- Commits en français, style `feat(core): …`, terminés par `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Ne jamais `git add` `Doc de travail/`, `.superpowers/`, `**/metamodel.json`.

## Review Focus

1. Un `metamodel.json` produit avant ce lot (sans `shortcuts` ni `seedHints`) doit toujours se charger dans le backend et dans `seed` → test Task 3.
2. Ligne de la table intermédiaire dont la colonne cible est nulle ou pointe vers une ligne absente : le raccourci ne doit ni planter ni compter une ligne qu'il n'affiche pas (compte = total de la page) → test Task 4.
3. Raccourci vers une table cible sans clé primaire, ou dont `fromColumn`/`toColumn` n'est pas un lien détecté de `via` : ignoré à la fusion avec avertissement, jamais une 500 → test Task 3.
4. Indication `fake` incompatible avec le type de la colonne (`"fake": "nom"` sur une DATE) : ignorée avec avertissement, `seed` n'échoue pas → test Task 3 (fusion) et Task 6 (générateur).
5. Recherche par N° de souscription exact → ouverture directe de la fiche CESTI, qui montre la section « Personnes » → vérifié en Task 7 (test d'API sur la base de démo SIOUCS + capture).

---

### Task 1: Lecteur MCD NatStar (`McdReader`)

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/mcd/McdReader.java`
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/mcd/McdTypeRule.java`
- Create: `engine/engine-core/src/test/resources/mcd/mini-natstar.json` (MCD **inventé**)
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/mcd/McdReaderTest.java`, `McdTypeRuleTest.java`

**Interfaces:**
- Consumes: `RawSchema(List<RawTable>, List<RawForeignKey>, List<String> warnings)`, `RawTable(schema, name, columns, primaryKey, comment)`, `RawColumn(name, nativeType, length, precision, scale, nullable, comment)`, `RawForeignKey(constraintName, fromTable, fromColumns, toTable, toColumns, onDeleteCascade)`, `Detector.detect(RawSchema, String source)`.
- Produces: `public RawSchema McdReader.read(Path file)` (lève `IllegalArgumentException` avec message français si JSON invalide ou racine non objet) ; `static String McdTypeRule.typeLetter(String column)` (lettre `V|C|D|I|F|E` ou `null` si repli).

Type natif émis par lettre (pour que `Detector` existant produise le bon `SqlType`) : `V`, `C` → `VARCHAR2` (longueur null) ; `D` → `DATE` ; `I`, `E` → `NUMBER` précision 18 échelle 0 ; `F` → `NUMBER` précision 18 échelle 2 ; repli → `VARCHAR2` + un avertissement récapitulatif unique `Colonnes de type inconnu, traitées comme texte : A.X, B.Y`. REFTO : type natif de la colonne de clé de la cible si la cible est dans le fichier, sinon `NUMBER(18,0)`.

Fixture `mini-natstar.json` (classes inventées, à écrire) : `ZZCLIENT` (PRIMARY `CLI_IIDE`, `CLI_VNOM` avec `text`, `CLI_DDATNAI` avec `text: null` et `descr`, `CLI_FMONTOT`, `CLI_EINDACT`, un attribut `memory`, un `SETOF` vers `ZZCONTRAT`, un `REFTO` vers une classe absente `ZZPAYS`, un attribut `CLI_TCURIEUX`) ; `ZZPHYS` (PRIMARY avec `variable: "PHS_IIDE"` et `inherit: "ZZCLIENT"`, `PHS_VPROF`) ; `ZZCONTRAT` (pas de PRIMARY, `CTR_IIDE`, `CTRRCNUMSOC`, REFTO `CTR_R_CLI_TITU` → `ZZCLIENT`, REFTO `CTR_R_CTR_ORIG` → `ZZCONTRAT`, REFTO `CTR_R_PRD_PROD` → `ZZPROD`) ; `ZZPROD` (PRIMARY `PRD_CCODPROD`) ; descr de classe `ZZCLIENT` = `Client (Classe historisée)`.

- [ ] **Step 1: Write the failing tests**

`McdTypeRuleTest` (paramétré) : `PER_VNOM→V`, `STIRCNUMSOC→C`, `DEMRIEXTSOCVIE→I`, `ADRRVPRMLGNADR→V`, `STIFMONITRCPL→F`, `DEM_DDATFIN→D`, `DEM_EACCNEC→E`, `STI_IIDE→I`, `TRC_AUTO→null`, `PHY_NSTATUSPER→null`.

`McdReaderTest` sur la fixture :
- `tablesSontLesClasses` : tables `ZZCLIENT, ZZPHYS, ZZCONTRAT, ZZPROD` ; commentaire de table `ZZCLIENT` = `Client (Classe historisée)`.
- `memoryEtSetofNeSontPasDesColonnes` : aucune colonne nommée comme l'attribut `memory` ou le `SETOF`.
- `libelleTextPuisDescr` : commentaire de `CLI_VNOM` = son `text` ; de `CLI_DDATNAI` = son `descr`.
- `typesParConvention` : `CLI_FMONTOT` → `NUMBER` p18 s2 ; `CLI_EINDACT` → `NUMBER` s0 ; `CLI_DDATNAI` → `DATE` ; `CLI_TCURIEUX` → `VARCHAR2` et un avertissement contenant `ZZCLIENT.CLI_TCURIEUX`.
- `cleSansPrimaryDeduiteDuIide` : PK `ZZCONTRAT` = `[CTR_IIDE]`, avertissement mentionnant `ZZCONTRAT`.
- `heritage` : PK `ZZPHYS` = `[CLI_IIDE]` (colonne ajoutée, même type que la PK parent), FK `ZZPHYS(CLI_IIDE)->ZZCLIENT`, avertissement mentionnant `PHS_IIDE` ignoré.
- `refto` : FK `CTR_R_CLI_TITU → ZZCLIENT` ; `CTR_R_PRD_PROD` de type `VARCHAR2` (type de `PRD_CCODPROD`) ; `CTR_R_CTR_ORIG` FK vers `ZZCONTRAT` et **nullable** ; `CTR_R_CLI_TITU` **non nullable** ; colonnes simples nullables ; PK non nullable.
- `cibleAbsente` : la colonne REFTO vers `ZZPAYS` existe, `NUMBER(18,0)`, pas de FK ; exactement un avertissement pour `ZZPAYS` qui liste la colonne.
- `detectionDeBoutEnBout` : `new Detector().detect(read(fixture), "mcd:mini")` → liens `ZZCONTRAT(CTR_R_CLI_TITU)->ZZCLIENT` (REFERENCE), `ZZPHYS(CLI_IIDE)->ZZCLIENT` (COMPOSITION) ; libellé de colonne `CLI_VNOM` = son `text`.
- `jsonInvalide` / `racineTableau` : `IllegalArgumentException` dont le message contient le nom du fichier.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./mvnw -pl engine/engine-core -am test -Dtest='McdReaderTest,McdTypeRuleTest' -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL (compilation : classes absentes).

- [ ] **Step 3: Implement `McdTypeRule.typeLetter` puis `McdReader.read`**

Algorithme de type (spec §1) : retirer 3 caractères puis un `_` éventuel ; si le reste commence par `R` ou `M` suivi d'une lettre de `VCDIFE`, retirer ce `R`/`M` ; première lettre ∈ `VCDIFE` sinon `null`. Lecture JSON avec `tools.jackson.databind.json.JsonMapper` (déjà utilisé par `Overrides`). Deux passes : (1) classes, PK, types de clés ; (2) colonnes et FK (pour typer les REFTO d'après la cible). Ordre des colonnes : PK d'abord, puis l'ordre du fichier. Nom de contrainte FK : `FK_<TABLE>_<COLONNE>`. Attribut non objet ou `kind` inconnu : ignoré avec avertissement.

- [ ] **Step 4: Run tests to verify they pass**

Même commande. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add engine/engine-core/src/main/java/fr/portailgen/core/mcd engine/engine-core/src/test/java/fr/portailgen/core/mcd engine/engine-core/src/test/resources/mcd
git commit -m "feat(core): lecteur du MCD NatStar (classes, clés, liens, types par convention)"
```

---

### Task 2: `analyse --mcd` et test d'acceptation sur le MCD réel

**Files:**
- Modify: `engine/engine-cli/src/main/java/fr/portailgen/cli/AnalyseCommand.java` (groupe `Source`)
- Test: `engine/engine-cli/src/test/java/fr/portailgen/cli/AnalyseCommandTest.java` (existant, ajouter des cas) ; Create `engine/engine-core/src/test/java/fr/portailgen/core/mcd/SioucsMcdAcceptanceTest.java`

**Interfaces:**
- Consumes: `McdReader.read(Path)` (Task 1).
- Produces: option `--mcd <fichier.json>`, exclusive avec `--ddl` et le groupe connecté ; `source` du métamodèle = `mcd:<nom du fichier>`.

- [ ] **Step 1: Write the failing tests**

`AnalyseCommandTest` : `analyseMcd` (fixture Task 1 copiée en ressource de test du CLI, ou référencée par chemin relatif) → code 0, `metamodel.json` écrit, `source` = `mcd:mini-natstar.json`, stdout contient `Métamodèle écrit` ; `mcdEtDdlExclusifs` → code ≠ 0 ; `mcdIntrouvable` → code ≠ 0, message `MCD introuvable`.

`SioucsMcdAcceptanceTest` : `Assumptions.assumeTrue(Files.exists(p))` avec `p` = `Doc de travail/MCD_SIOUCS_mini.json` résolu en remontant depuis le répertoire courant jusqu'à la racine du dépôt (dossier contenant `mvnw`). Assertions (valeurs calculées sur le fichier réel pendant la conception) : 14 tables ; nombre total de colonnes = 676 (attributs non `memory`, non `SETOF`, hors entrée PRIMARY, + la colonne de clé héritée de PEPHYSIQ) ; par table : CEDEM 27, CEEMI 118, CEMVTTST 85, CEOPE 15, CESTI 142, CETRACON 26, CLTRANS 29, CLADRROL 9, PEPERSON 72, PEPHYSIQ 67, PEPERROL 9, PEADRESS 28, PEDMCBAN 29, PEMANDAT 20 ; PK `CEEMI` = `[EMI_IIDE]` ; PK `PEPHYSIQ` = `[PER_IIDE]` ; liens détectés contenant `CLADRROL(ADO_R_PER_PROP)->PEPERSON`, `CLADRROL(ADO_R_STI)->CESTI`, `CLADRROL(ADO_R_ADR)->PEADRESS`, `CLADRROL(ADO_R_PRL)->PEPERROL`, `CEEMI(EMI_R_STI_LIESTI)->CESTI`, `CEMVTTST(MST_R_EMI_GENMVT)->CEEMI`, `PEPHYSIQ(PER_IIDE)->PEPERSON`, `CLTRANS(TRA_R_TRC_TRACON)->CETRACON` ; type de `CLTRANS.TRA_R_TRC_TRACON` = STRING ; aucune colonne dont le nom figure comme attribut `memory` ou `SETOF`. Ce test ne copie aucune donnée du fichier dans le dépôt.

- [ ] **Step 2: Run to verify failure** — `./mvnw -pl engine/engine-cli -am test -Dtest='AnalyseCommandTest,SioucsMcdAcceptanceTest' -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3: Implement** — `@Option(names = "--mcd", description = "Modèle NatStar exporté en JSON (MCD)") Path mcd;` dans `Source` ; branche `call()` calquée sur `--ddl` (`MCD introuvable : …`, `MCD illisible (…) : …`).
- [ ] **Step 4: Run to verify pass** — même commande → PASS (et le test d'acceptation **s'exécute** sur ce poste : vérifier dans le rapport surefire qu'il n'est pas « skipped »).
- [ ] **Step 5: Commit** — `feat(cli): analyse --mcd (modèle NatStar)`.

---

### Task 3: Métamodèle et overrides — raccourcis, indications de génération

**Files:**
- Create: `engine/engine-core/src/main/java/fr/portailgen/core/model/MetaShortcut.java`, `MetaSeedHints.java`
- Modify: `model/MetaModel.java`, `model/MetaModelJson.java` (si nécessaire pour la compatibilité), `overrides/Overrides.java`, `overrides/OverridesMerger.java`
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/overrides/OverridesMergerTest.java` (ajouts), `model/MetaModelJsonTest.java` (ajouts)

**Interfaces:**
- Produces:
  - `record MetaShortcut(String id, String table, String via, String fromColumn, String toColumn, String targetTable, String label, List<String> viaColumns)` ; `static String idOf(String table, String via, String fromColumn, String toColumn)` = `table + ">" + via + "(" + fromColumn + "," + toColumn + ")"`.
  - `record MetaSeedHints(Map<String, TableSeed> tables)` ; `record TableSeed(String mainParent, Integer minPerParent, Map<String, ColumnFake> columns)` ; `record ColumnFake(String fake, List<String> values)`. Collections nulles → vides.
  - `MetaModel(String source, List<MetaTable> tables, List<MetaLink> links, String centralTable, List<MetaShortcut> shortcuts, MetaSeedHints seedHints)` + constructeur à 4 arguments conservé (raccourcis vides, indications vides) ; `List<MetaShortcut> shortcutsFrom(String table)` (`@JsonIgnore`).
  - `Overrides` : section racine `shortcuts: List<ShortcutOverride(table, via, fromColumn, toColumn, label, viaColumns)>` ; `ColumnOverride(label, hidden, fake, fakeValues)` ; `TableOverride` + `SeedOverride seed(mainParent, minPerParent)`.
  - Valeurs `fake` admises (constante `MetaSeedHints.FAKES`) : `nom, prenom, ville, codePostal, adresse, telephone, email, iban, montant, dateNaissance, datePassee, code`. Types compatibles : `montant` → DECIMAL/INTEGER ; `dateNaissance`, `datePassee` → DATE/TIMESTAMP ; `code` → STRING/INTEGER ; les autres → STRING/TEXT.

- [ ] **Step 1: Write the failing tests**

`OverridesMergerTest` :
- `raccourciValide` : modèle `P`, `V(V_R_P → P, V_R_C → C)`, `C` ; override `{table:P, via:V, fromColumn:V_R_P, toColumn:V_R_C, label:"Contrats", viaColumns:[V_DDEB]}` → `shortcuts` contient `MetaShortcut(idOf(P,V,V_R_P,V_R_C), P, V, V_R_P, V_R_C, C, "Contrats", [V_DDEB])`.
- `raccourciOrphelin` (5 cas, chacun ignoré avec un avertissement nommant le raccourci) : table inconnue ; `via` inconnue ; `fromColumn` n'est pas un lien de `via` vers `table` ; `toColumn` n'est pas un lien de `via` ; cible sans clé primaire ; `viaColumns` nommant une colonne inconnue → colonne retirée avec avertissement, raccourci gardé.
- `labelParDefaut` : sans `label` → libellé de la table cible.
- `fakeCompatible` / `fakeIncompatible` : `fake: nom` sur STRING → recopié dans `seedHints` ; sur DATE → ignoré, avertissement ; valeur inconnue `fake: "licorne"` → ignorée, avertissement listant les valeurs admises.
- `seedMainParent` : `seed.mainParent` = colonne de départ d'un lien sortant de la table → recopié ; colonne qui n'est pas un lien → ignoré, avertissement ; `minPerParent` < 0 → ignoré, avertissement.

`MetaModelJsonTest` : `ancienFormatSansRaccourcis` — un JSON de métamodèle sans `shortcuts` ni `seedHints` se relit avec listes/maps vides ; aller-retour d'un modèle avec raccourci et indications identique.

- [ ] **Step 2: Run to verify failure** — `./mvnw -pl engine/engine-core -am test -Dtest='OverridesMergerTest,MetaModelJsonTest' -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3: Implement** — records et fusion ; mettre à jour les 10 appels `new MetaModel(` existants seulement s'ils doivent propager les nouveaux champs (sinon constructeur à 4 arguments). `OverridesMerger.merge` doit conserver `shortcuts`/`seedHints` à travers toute reconstruction du modèle.
- [ ] **Step 4: Run** `./mvnw verify` (tous modules) → PASS.
- [ ] **Step 5: Commit** — `feat(core): raccourcis et indications de génération dans overrides et métamodèle`.

---

### Task 4: API — raccourcis dans les relations et page dédiée

**Files:**
- Modify: `engine/engine-api/src/main/java/fr/portailgen/api/SqlBuilder.java`, `RowRepository.java`, `TablePages.java`, `ObjetsController.java`
- Test: `engine/engine-api/src/test/java/fr/portailgen/api/` — `SqlBuilderTest` (ajouts), `ShortcutApiTest.java` (nouveau, Testcontainers, sur le modèle des tests d'API existants)

**Interfaces:**
- Consumes: `MetaModel.shortcuts()`, `shortcutsFrom(table)`, `MetaShortcut` (Task 3).
- Produces:
  - `SqlBuilder.Query selectShortcut(MetaShortcut s, MetaTable via, MetaTable target, int page, int size)` / `Query countShortcut(MetaShortcut s, MetaTable via, MetaTable target)` : `FROM via v JOIN target t ON t.<pk> = v.<toColumn> WHERE v.<fromColumn> = ?` ; colonnes sélectionnées : celles de la cible (comme `selectList(target)`) + `viaColumns` aliasées `"via:<COLONNE>"` ; tri par clé de la cible puis clé de `via` ; une ligne par ligne de `via` (spec §2).
  - `RowRepository.shortcut(MetaShortcut s, List<String> parentPk, int page, int size) : Page<Map<String,Object>>`, `long countShortcut(MetaShortcut s, List<String> parentPk)`.
  - `TablePages.shortcutPage(MetaShortcut s, Page<Map<String,Object>> p) : TablePage` : colonnes = `viaColumns` (`ColumnInfo("via:<C>", libellé, type)`, libellé suffixé ` (<libellé de via>)` s'il collisionne avec un libellé de colonne de la cible) puis `columns(target)` ; `RowSummary.id` = id de la ligne **cible**.
  - `GET /objets/{table}/{id}/relations` : ajoute pour chaque raccourci de la table `Relation(s.id(), "SHORTCUT", s.targetTable(), s.label(), "SHORTCUT", count, null)`, **placés avant** les parents et enfants ; retire la relation `CHILDREN` dont le lien est `via(fromColumn)->table` d'un raccourci de cette table.
  - `GET /objets/{table}/{id}/relations/{linkId}` : si `linkId` est l'id d'un raccourci de `table` → `shortcutPage` ; raccourci d'une autre table → 404 « Lien inconnu ».

- [ ] **Step 1: Write the failing tests**

`ShortcutApiTest` (schéma de test inventé `P(ID)`, `C(ID, NUM)`, `V(ID, V_R_P, V_R_C, V_DDEB)`, raccourci `P → C` via `V`, label « Contrats ») avec données : P1 lié à C1 deux fois (deux lignes V, dates différentes) et à C2 ; une ligne V de P1 avec `V_R_C` nul ; une ligne V de P1 vers un C inexistant (pas de FK dans le schéma de test) ; P2 sans ligne V.
- `relationsContiennentLeRaccourciEnTete` : 1re relation de P1 = direction `SHORTCUT`, table `C`, label `Contrats`, count 3 ; aucune relation `CHILDREN` de table `V` pour ce lien.
- `pageDuRaccourci` : total 3, 3 items, ids = ids de C1, C1, C2, première colonne `via:V_DDEB`, valeurs de date distinctes pour les deux lignes C1.
- `compteEgalTotal` (Review Focus 2) : count de la relation = total de la page = 3 (les lignes à cible nulle ou absente ne sont ni comptées ni listées).
- `p2SansLigne` : count 0, page vide.
- `raccourciDUneAutreTable` → 404 ; `pagination` : size 2 → 2 items, total 3.
- `ancienModeleSansRaccourcis` : backend démarré sur un modèle sans raccourcis → relations inchangées (pas de `SHORTCUT`).

`SqlBuilderTest` : SQL du raccourci contient les identifiants quotés et un seul `?`.

- [ ] **Step 2: Run to verify failure** — `./mvnw -pl engine/engine-api -am test -Dtest='ShortcutApiTest,SqlBuilderTest' -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3: Implement** selon Interfaces.
- [ ] **Step 4: Run** `./mvnw verify` → PASS.
- [ ] **Step 5: Commit** — `feat(api): raccourcis à travers une table intermédiaire`.

---

### Task 5: UI — sections raccourcis dans la fiche dossier et vue complète

**Files:**
- Modify: `engine/engine-ui/src/api.ts` (`RelationInfo.direction: 'PARENT' | 'CHILDREN' | 'SHORTCUT'`), `DossierFiche.tsx`, `RelatedView.tsx`, `useDossierData.ts` si les sections y sont calculées
- Test: `DossierFiche.test.tsx`, `RelatedView.test.tsx` (ajouts)

**Interfaces:**
- Consumes: relations `SHORTCUT` (Task 4) : `table` = table cible, `linkId` = id du raccourci ; page via l'endpoint existant `relations/{linkId}`.
- Produces: rien de nouveau pour les tâches suivantes.

- [ ] **Step 1: Write the failing tests**
  - `DossierFiche` : `afficheLesRaccourcisEnTete` — relations `[CHILDREN « Adresses », SHORTCUT « Souscriptions » (count 3)]` → la première section a pour titre « Souscriptions » et le compteur 3 ; ses lignes ouvrent `#/o/CESTI/<id>` (table cible) ; « Voir les 3 » mène à `#/o/{table}/{id}/r/{linkId du raccourci}`.
  - `RelatedView` : `vueCompleteDUnRaccourci` — `linkId` d'un raccourci → titre « Souscriptions », tableau avec la colonne `via:…` et pagination.
- [ ] **Step 2: Run to verify failure** — `npm test -w engine/engine-ui` → FAIL sur ces tests.
- [ ] **Step 3: Implement** — traiter `SHORTCUT` comme `CHILDREN` pour le rendu, en tête des sections, sans changer de route.
- [ ] **Step 4: Run** `npm test -w engine/engine-ui` et `npm run build -w engine/engine-ui` → PASS.
- [ ] **Step 5: Commit** — `feat(ui): sections raccourcis dans la fiche dossier`.

---

### Task 6: `seed` — indications `fake`, parent principal, minimum par parent, colonnes jamais vides

**Files:**
- Modify: `engine/engine-core/src/main/java/fr/portailgen/core/seed/FakeDataGenerator.java` (et `DemoSchemaWriter.java` si nécessaire)
- Test: `engine/engine-core/src/test/java/fr/portailgen/core/seed/FakeDataGeneratorTest.java` (ajouts ; Testcontainers comme les tests existants)

**Interfaces:**
- Consumes: `MetaModel.seedHints()` (Task 3), `MetaTable.displayColumns()`, `searchColumns()`.
- Produces: comportement de `seed` utilisé par Task 7 ; aucune nouvelle API.

Règles (spec §1 nullabilité, §3) :
- Colonne avec `fake` → valeur générée selon le type d'indication, jamais NULL. `code` + `values` → tirage dans la liste ; `code` sans liste → code alphanumérique majuscule de 3 à 4 caractères. `nom`/`prenom`/`ville` → listes françaises déjà utilisées par le générateur (les étendre si besoin). `codePostal` → 5 chiffres plausibles ; `telephone` → `0X XX XX XX XX` ; `email` → `prenom.nom@exemple.fr` en minuscules sans accents ; `iban` → `FR76` + 23 chiffres ; `montant` → décimal positif à 2 décimales ; `dateNaissance` → 1930–2000 ; `datePassee` → 1990–aujourd'hui.
- Colonne de `displayColumns` ou `searchColumns` → jamais NULL.
- Sans indication, valeurs plausibles : dates non contraintes par les règles existantes entre 1990-01-01 et aujourd'hui ; DECIMAL ≥ 0 à 2 décimales ; INTEGER issu d'une lettre `E` (nom de colonne dont `McdTypeRule.typeLetter` = `E`) ∈ {0, 1}. Les règles spécifiques existantes (naissance, décès, tokens `NOM`/`PRENOM`) restent prioritaires pour la démo actuelle.
- `seed.mainParent` → ce lien est le parent principal de la table ; `minPerParent = n` → chaque ligne parente reçoit entre `n` et `max(n, MAX_CHILDREN)` lignes.
- Les liens non principaux d'une ligne restent tirés au hasard (spec §3, accepté).

- [ ] **Step 1: Write the failing tests**
  - `fakeNomPrenom` : modèle avec colonnes `PER_VNOM` (`fake: nom`), `PER_VPRN` (`fake: prenom`) nullables → 0 NULL sur 500 lignes, chaque valeur ∈ liste des noms/prénoms du générateur.
  - `colonnesAffichageJamaisVides` : colonne nullable en `displayColumns` → 0 NULL.
  - `fakeCodeValues` : valeurs ⊂ `["ARB","STI"]`.
  - `fakeIncompatibleIgnore` (Review Focus 4) : modèle dont `seedHints` porte `fake: nom` sur une DATE (construit à la main) → `fill` réussit, dates valides.
  - `mainParentEtMinimum` : `V` a deux liens obligatoires vers `A` et `P` ; `seed: {mainParent: V_R_P, minPerParent: 1}` → chaque ligne de `P` a ≥ 1 ligne de `V`.
  - `plausibiliteParDefaut` : toutes les DATE hors règles spécifiques ∈ [1990-01-01, aujourd'hui] ; tous les DECIMAL ≥ 0 ; colonnes `*_E…` ∈ {0,1}.
  - Tests existants du générateur inchangés et verts.
- [ ] **Step 2: Run to verify failure** — `./mvnw -pl engine/engine-core -am test -Dtest=FakeDataGeneratorTest -Dsurefire.failIfNoSpecifiedTests=false` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `./mvnw verify` → PASS.
- [ ] **Step 5: Commit** — `feat(core): seed guidé par overrides (fake, parent principal, minimum par parent)`.

---

### Task 7: Projet client `clients/sioucs`, démo de bout en bout, captures et documentation

**Files:**
- Create: `clients/sioucs/overrides.json`, `clients/sioucs/docker-compose.yml` (PostgreSQL 16, port **5434**, base/utilisateur/mot de passe `sioucs`), `clients/sioucs/backend/` (copie adaptée de `clients/demo/backend` : `pom.xml` artefact `sioucs-backend`, `application.yml` `portail.metamodel: ../metamodel.json`, datasource `jdbc:postgresql://localhost:5434/sioucs`, Hikari read-only), `clients/sioucs/frontend/` (copie adaptée, `<PortailApp apiBaseUrl="/api/v1" title="SIOUCS — historique assurance vie" />`, port Vite 5174, proxy `/api` → backend sur 8081)
- Modify: `pom.xml` racine (module `clients/sioucs/backend`), `package.json` racine (workspace `clients/sioucs/frontend`), `.gitignore` (`clients/sioucs/metamodel.json`), `README.md`, `CLAUDE.md`
- Create: `docs/superpowers/plans/lot3-captures/*.png`
- Test: `clients/sioucs/backend/src/test/java/.../SioucsDemoIT.java` — opt-in (`assumeTrue` sur la présence de `clients/sioucs/metamodel.json` et d'une base joignable sur 5434), exclu de la CI par l'assomption.

**Interfaces:**
- Consumes: tout ce qui précède.

`overrides.json` (spec §4) : `centralTable: PEPERSON` ; libellés de tables lisibles et accentués (ex. CESTI « Souscription », CEEMI « Émission », CEMVTTST « Mouvement technique », CLADRROL « Adresse rôle », PEDMCBAN « Domiciliation bancaire ») ; `displayColumns` PEPERSON `[PER_VNOM, PER_VPRN]`, CESTI `[STI_IIDE]` ; `listColumns` de 4 à 7 colonnes pour chaque table de plus de 20 colonnes ; `searchColumns` PEPERSON `[PER_VNOM, PER_VPRN]`, CESTI `[STI_IIDE, STIRCNUMSOC]`, toutes les autres `[]` ; badge PEPERSON `{column: PER_DDATDEC, text: "Décédé le {value}"}` ; raccourcis PEPERSON → « Souscriptions » (`ADO_R_PER_PROP` → `ADO_R_STI`, `viaColumns [ADO_DDATEFFROL, ADO_DDATFINROL]`) et CESTI → « Personnes » (`ADO_R_STI` → `ADO_R_PER_PROP`, mêmes `viaColumns`) ; `fake` : `PER_VNOM` nom, `PER_VPRN` prenom, `PER_DDATNAI` dateNaissance, `PHY_VLIEUNAI` ville, `ADR_VLG*`/`ADRRVPRMLGNADR` adresse, `ADR_CCODPOS` codePostal, `PER_VNUMTELPOR` telephone, `DMC_CCODIBAN` iban, montants `F` des listes, codes listés `fakeValues` inventés ; `seed` : CLADRROL `{mainParent: ADO_R_PER_PROP, minPerParent: 1}`, CEEMI `{mainParent: EMI_R_STI_LIESTI, minPerParent: 1}`, CEMVTTST `{mainParent: MST_R_EMI_GENMVT, minPerParent: 1}`, PEPHYSIQ `{mainParent: PER_IIDE}` ; décès : `PER_DDATDEC` rempli pour une minorité via les règles existantes ou `fake: datePassee` sur une fraction — au choix du builder, documenté. Colonnes techniques (`*_CIDEUTI`, `*_DDATMAJ`, `*_DDATSAI`, `*_DDATDERHIS`) masquées si elles encombrent les écrans.

- [ ] **Step 1: Générer et charger**
```bash
docker compose -f clients/sioucs/docker-compose.yml up -d
./mvnw -q -pl engine/engine-cli -am package -DskipTests
java -jar engine/engine-cli/target/portail-cli.jar analyse --mcd "Doc de travail/MCD_SIOUCS_mini.json" --overrides clients/sioucs/overrides.json --out clients/sioucs/metamodel.json
java -jar engine/engine-cli/target/portail-cli.jar seed --metamodel clients/sioucs/metamodel.json --jdbc-url jdbc:postgresql://localhost:5434/sioucs --user sioucs --password sioucs --rows 10000
```
Expected : `Métamodèle écrit : … (14 tables, …, table centrale : PEPERSON)` ; avertissements attendus seulement (cibles absentes, types inconnus, PK héritée) — aucun avertissement d'override orphelin ; `seed` sans erreur.

- [ ] **Step 2: Test opt-in `SioucsDemoIT`** (contre l'API démarrée en test sur la base 5434) : recherche d'un nom existant → groupe PEPERSON non vide ; recherche d'un `STI_IIDE` existant → `direct.table = CESTI` ; relations de cette fiche → première = `SHORTCUT` « Personnes », count ≥ 1 ; relations d'une personne → première = `SHORTCUT` « Souscriptions », count ≥ 1, aucune relation `CHILDREN` de table CLADRROL ; chaque appel < 2 s.
Run: `./mvnw -pl clients/sioucs/backend -am verify` → PASS (le test s'exécute, pas « skipped »).

- [ ] **Step 3: Démo dans le navigateur** — `./mvnw -pl engine/engine-api -am install -DskipTests`, `./mvnw -pl clients/sioucs/backend spring-boot:run`, `npm run dev -w clients/sioucs/frontend`. Parcourir le scénario de la spec (Intention) et corriger `overrides.json` jusqu'à des écrans propres (aucune valeur absurde, aucune erreur console). Mesurer 3 recherches et 3 fiches (CESTI, CEEMI à plus de 100 colonnes) : toutes < 2 s ; consigner les mesures dans le rapport.

- [ ] **Step 4: Captures** — `docs/superpowers/plans/lot3-captures/` : `01-accueil.png`, `02-recherche-nom.png`, `03-fiche-personne.png` (section Souscriptions en tête), `04-fiche-souscription.png` (section Personnes), `05-emissions.png`, `06-mouvements.png`, `07-recherche-numero.png`. Données fictives uniquement.

- [ ] **Step 5: Documentation** — `CLAUDE.md` : source `--mcd` (format NatStar, règles de la spec §1 en 5 lignes), `shortcuts`, `fake`/`fakeValues`, `seed`, projet `clients/sioucs` et ses ports, `Doc de travail/` git-ignoré ; retirer « Signification de Zetyp » des points ouverts au profit de la règle connue (préfixe de 4 caractères, table incomplète, non fournie). `README.md` : section « Générer un portail depuis un MCD NatStar ».

- [ ] **Step 6: Vérification finale** — `./mvnw verify`, `npm test -w engine/engine-ui`, `npm run build -w clients/demo/frontend`, `npm run build -w clients/sioucs/frontend` → tout vert ; `git status` ne montre ni `Doc de travail/` ni `metamodel.json`.

- [ ] **Step 7: Commit**
```bash
git add clients/sioucs pom.xml package.json package-lock.json .gitignore README.md CLAUDE.md docs/superpowers/plans/lot3-captures
git commit -m "feat(sioucs): portail SIOUCS généré depuis le MCD, démo et captures"
```
