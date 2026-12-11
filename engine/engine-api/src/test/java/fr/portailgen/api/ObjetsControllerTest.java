package fr.portailgen.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import fr.portailgen.core.ddl.OracleDdlReader;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaModelJson;
import fr.portailgen.core.overrides.Overrides;
import fr.portailgen.core.overrides.OverridesMerger;
import fr.portailgen.core.seed.DemoSchemaWriter;
import fr.portailgen.core.seed.FakeDataGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
@SpringBootTest(classes = ObjetsControllerTest.TestApp.class)
@AutoConfigureMockMvc
class ObjetsControllerTest {

  @Configuration
  @EnableAutoConfiguration
  static class TestApp {
  }

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  static Path modelFile;

  @BeforeAll
  static void seed() throws Exception {
    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl(PG.getJdbcUrl());
    ds.setUser(PG.getUsername());
    ds.setPassword(PG.getPassword());
    var raw = new OracleDdlReader().read(Path.of("../../clients/demo/ddl/historique_assurance_vie.sql"));
    var detected = new Detector().detect(raw, "demo");
    MetaModel model = new OverridesMerger()
        .merge(detected, Overrides.read(Path.of("../../clients/demo/overrides.json"))).model();
    new DemoSchemaWriter().recreate(ds, model);
    new FakeDataGenerator().fill(ds, model, 50, 42L);
    var jdbc = new JdbcTemplate(ds);
    jdbc.update("INSERT INTO \"CONTRAT\" (\"NUM_CTR\", \"ASSURE_R_PERSONNE\") VALUES ('ORPH/~% é', 987654321)");
    modelFile = Files.createTempFile("metamodel", ".json");
    MetaModelJson.write(model, modelFile);
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url", PG::getJdbcUrl);
    r.add("spring.datasource.username", PG::getUsername);
    r.add("spring.datasource.password", PG::getPassword);
    r.add("portail.metamodel", () -> modelFile.toString());
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  /** Contrôleur sur un contexte fixe construit pour le test (sans recherche globale). */
  static ObjetsController controller(MetaModel m, RowRepository repo) {
    return new ObjetsController(PortailContextSource.fixed(new PortailContext(m, repo, new TablePages(m), null)));
  }

  @Test
  void listsObjects() throws Exception {
    mvc.perform(get("/api/v1/objets"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(6))
        .andExpect(jsonPath("$[?(@.name=='PERSONNE')].central").value(true))
        .andExpect(jsonPath("$[?(@.name=='JOURNAL_EDITION')].openable").value(false))
        .andExpect(jsonPath("$[?(@.name=='CONTRAT')].openable").value(true));
  }

  @Test
  void ficheHasDecodedLinks() throws Exception {
    String ctr = jdbc.queryForObject("SELECT \"NUM_CTR\" FROM \"CONTRAT\" WHERE \"NUM_CTR\" <> 'ORPH/~% é' LIMIT 1",
        String.class);
    Long pers = jdbc.queryForObject("SELECT \"ASSURE_R_PERSONNE\" FROM \"CONTRAT\" WHERE \"NUM_CTR\" = ?",
        Long.class, ctr);
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}", RowId.encode(List.of(ctr))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.table").value("CONTRAT"))
        .andExpect(jsonPath("$.fields[?(@.name=='ASSURE_R_PERSONNE')].link.table").value("PERSONNE"))
        .andExpect(jsonPath("$.fields[?(@.name=='ASSURE_R_PERSONNE')].link.id")
            .value(RowId.encode(List.of(pers))))
        .andExpect(jsonPath("$.fields[?(@.name=='MT_EPARGNE')].type").value("DECIMAL"));
  }

  @Test
  void serializesDatesAndDecimalsAsStrings() throws Exception {
    String ctr = jdbc.queryForObject(
        "SELECT \"NUM_CTR\" FROM \"CONTRAT\" WHERE \"MT_EPARGNE\" IS NOT NULL AND \"DT_EFF_CTR\" IS NOT NULL LIMIT 1",
        String.class);
    String body = mvc.perform(get("/api/v1/objets/CONTRAT/{id}", RowId.encode(List.of(ctr))))
        .andReturn().getResponse().getContentAsString();
    assertThat(body).containsPattern("\"name\":\"MT_EPARGNE\"[^}]*\"value\":\"[0-9]+\\.[0-9]+\"");
    assertThat(body).containsPattern("\"name\":\"DT_EFF_CTR\"[^}]*\"value\":\"\\d{4}-\\d{2}-\\d{2}\"");
  }

  @Test
  void relationsBothDirections() throws Exception {
    Long pers = jdbc.queryForObject("SELECT \"ID_PERSONNE\" FROM \"PERSONNE\" LIMIT 1", Long.class);
    String id = RowId.encode(List.of(pers));
    mvc.perform(get("/api/v1/objets/PERSONNE/{id}/relations", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.direction=='CHILDREN' && @.table=='CONTRAT')]").isNotEmpty())
        .andExpect(jsonPath("$[?(@.direction=='CHILDREN' && @.table=='ADRESSE')]").isNotEmpty())
        .andExpect(jsonPath("$[?(@.direction=='CHILDREN' && @.table=='BENEFICIAIRE')]").isNotEmpty())
        .andExpect(jsonPath("$[0].direction").value("PARENT"));
    String ctr = jdbc.queryForObject("SELECT \"NUM_CTR\" FROM \"CONTRAT\" WHERE \"NUM_CTR\" <> 'ORPH/~% é' LIMIT 1",
        String.class);
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}/relations", RowId.encode(List.of(ctr))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.direction=='PARENT' && @.table=='PERSONNE')].count").value(1));
  }

  @Test
  void childrenViaEncodedLinkId() throws Exception {
    String ctr = jdbc.queryForObject(
        "SELECT \"NUM_CTR\" FROM \"VERSEMENT\" GROUP BY 1 ORDER BY count(*) DESC LIMIT 1", String.class);
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}/relations/{linkId}", RowId.encode(List.of(ctr)),
            "VERSEMENT(NUM_CTR)->CONTRAT"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(org.hamcrest.Matchers.greaterThan(0)))
        .andExpect(jsonPath("$.items[0].display").exists());
    // forme deja encodee telle qu'envoyee par un client HTTP
    mvc.perform(get(java.net.URI.create("/api/v1/objets/CONTRAT/" + RowId.encode(List.of(ctr))
            + "/relations/VERSEMENT%28NUM_CTR%29-%3ECONTRAT?page=0&size=5")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(5));
  }

  @Test
  void compositeKeyFiche() throws Exception {
    Map<String, Object> any = jdbc.queryForMap("SELECT \"NUM_CTR\", \"NUM_ORDRE\" FROM \"BENEFICIAIRE\" LIMIT 1");
    mvc.perform(get("/api/v1/objets/BENEFICIAIRE/{id}",
            RowId.encode(List.of(any.get("NUM_CTR"), any.get("NUM_ORDRE")))))
        .andExpect(status().isOk());
  }

  @Test
  void specialCharactersInKeyRoundTrip() throws Exception {
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}", RowId.encode(List.of("ORPH/~% é"))))
        .andExpect(status().isOk());
  }

  @Test
  void orphanLinkIs404NotError() throws Exception {
    String id = RowId.encode(List.of("ORPH/~% é"));
    String target = RowId.encode(List.of(987654321L));
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fields[?(@.name=='ASSURE_R_PERSONNE')].link.id").value(target));
    mvc.perform(get("/api/v1/objets/PERSONNE/{id}", target))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value("Élément introuvable"));
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}/relations", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.direction=='PARENT' && @.table=='PERSONNE')].count").value(0));
  }

  @Test
  void badIdsAreNotFound() throws Exception {
    mvc.perform(get("/api/v1/objets/PERSONNE/not-base64!!")).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/objets/JOURNAL_EDITION/{id}", RowId.encode(List.of("1"))))
        .andExpect(status().isNotFound());
  }

  @Test
  void injectionAttemptsAre404() throws Exception {
    mvc.perform(get("/api/v1/objets/pg_user"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value("Élément introuvable"));
    mvc.perform(get("/api/v1/objets/PERSONNE%22%3BDROP")).andExpect(status().isNotFound());
    assertThat(jdbc.queryForObject("SELECT count(*) FROM \"PERSONNE\"", Long.class)).isEqualTo(50);
  }

  @Test
  void pageSizeCapped() throws Exception {
    mvc.perform(get("/api/v1/objets/PERSONNE?size=1000"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(100))
        .andExpect(jsonPath("$.total").value(50));
    mvc.perform(get("/api/v1/objets/PERSONNE?page=-3&size=0"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(20));
  }

  @Test
  void keylessTableListedButNotOpenable() throws Exception {
    mvc.perform(get("/api/v1/objets/JOURNAL_EDITION"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(org.hamcrest.Matchers.nullValue()));
  }

  @Test
  void blankDisplayFallsBackToLabelAndKey() throws Exception {
    jdbc.update("INSERT INTO \"PERSONNE\" (\"ID_PERSONNE\") VALUES (777001)");
    try {
      String id = RowId.encode(List.of(777001L));
      mvc.perform(get("/api/v1/objets/PERSONNE/{id}", id))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.display").value("Personne 777001"));
      String list = mvc.perform(get("/api/v1/objets/PERSONNE?size=100")).andReturn().getResponse()
          .getContentAsString();
      assertThat(list).contains("\"display\":\"Personne 777001\"").doesNotContain("\"display\":\"\"");
    } finally {
      jdbc.update("DELETE FROM \"PERSONNE\" WHERE \"ID_PERSONNE\" = 777001");
    }
  }

  @Test
  void hiddenForeignKeyStillNavigates() throws Exception {
    String ctr = jdbc.queryForObject("SELECT \"NUM_CTR\" FROM \"CONTRAT\" WHERE \"NUM_CTR\" <> 'ORPH/~% é' LIMIT 1",
        String.class);
    Long pers = jdbc.queryForObject("SELECT \"ASSURE_R_PERSONNE\" FROM \"CONTRAT\" WHERE \"NUM_CTR\" = ?",
        Long.class, ctr);
    MetaModel m = MetaModelJson.read(modelFile);
    var tables = m.tables().stream().map(t -> !t.name().equals("CONTRAT") ? t
        : new fr.portailgen.core.model.MetaTable(t.name(), t.label(), t.columns().stream()
            .map(c -> !c.name().equals("ASSURE_R_PERSONNE") ? c : new fr.portailgen.core.model.MetaColumn(
                c.name(), c.label(), c.type(), c.nativeType(), c.length(), c.precision(), c.scale(),
                c.nullable(), true)).toList(), t.primaryKey(), t.displayColumns())).toList();
    MetaModel hidden = new MetaModel(m.source(), tables, m.links(), m.centralTable());
    var ctl = controller(hidden, new RowRepository(jdbc, hidden));
    var fiche = ctl.fiche("CONTRAT", RowId.encode(List.of(ctr)));
    assertThat(fiche.fields()).extracting(f -> f.name()).doesNotContain("ASSURE_R_PERSONNE");
    var rel = ctl.relations("CONTRAT", RowId.encode(List.of(ctr))).stream()
        .filter(r -> r.direction().equals("PARENT") && r.table().equals("PERSONNE")).findFirst().orElseThrow();
    assertThat(rel.count()).isEqualTo(1);
    assertThat(rel.id()).isEqualTo(RowId.encode(List.of(pers)));
  }

  @Test
  void parentRelationCarriesTargetIdOrNull() throws Exception {
    String orph = RowId.encode(List.of("ORPH/~% é"));
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}/relations", orph))
        .andExpect(jsonPath("$[?(@.direction=='PARENT' && @.table=='PERSONNE')].id")
            .value(org.hamcrest.Matchers.contains(org.hamcrest.Matchers.nullValue())));
  }

  @Test
  void selfLinkRelationsAreDisambiguated() throws Exception {
    Long pers = jdbc.queryForObject("SELECT \"ID_PERSONNE\" FROM \"PERSONNE\" LIMIT 1", Long.class);
    String body = mvc.perform(get("/api/v1/objets/PERSONNE/{id}/relations", RowId.encode(List.of(pers))))
        .andReturn().getResponse().getContentAsString();
    assertThat(body).contains("\"label\":\"Personne (Conjoint ou partenaire)\"");
    // les autres relations gardent le libellé simple
    assertThat(body).contains("\"label\":\"Contrat\"").doesNotContain("\"label\":\"Contrat (");
  }

  @Test
  void listReturnsColumnsAndAlignedValues() throws Exception {
    mvc.perform(get("/api/v1/objets/PERSONNE"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.columns[0].name").value("NOM"))
        .andExpect(jsonPath("$.columns[0].label").value("Nom"))
        .andExpect(jsonPath("$.columns.length()").value(4))
        .andExpect(jsonPath("$.items[0].values.length()").value(4))
        .andExpect(jsonPath("$.items[0].display").exists());
  }

  @Test
  void listFiltersWithQ() throws Exception {
    jdbc.update("INSERT INTO \"PERSONNE\" (\"ID_PERSONNE\", \"NOM\", \"PRENOM\") VALUES (700010, 'DUPONTEL', 'Qux')");
    try {
      String body = mvc.perform(get("/api/v1/objets/PERSONNE").param("q", "dupontel"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.total").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
          .andExpect(jsonPath("$.items[*].values[0].value",
              org.hamcrest.Matchers.hasItem("DUPONTEL")))
          .andReturn().getResponse().getContentAsString();
      assertThat(body.toUpperCase()).contains("DUPONTEL");
    } finally {
      jdbc.update("DELETE FROM \"PERSONNE\" WHERE \"ID_PERSONNE\" = 700010");
    }
    mvc.perform(get("/api/v1/objets/PERSONNE").param("q", "a")).andExpect(jsonPath("$.total").value(50));
    mvc.perform(get("/api/v1/objets/PERSONNE").param("q", "  ")).andExpect(jsonPath("$.total").value(50));
    mvc.perform(get("/api/v1/objets/PERSONNE").param("q", "zzzzzzzz")).andExpect(jsonPath("$.total").value(0));
    mvc.perform(get("/api/v1/objets/JOURNAL_EDITION").param("q", "abc")).andExpect(jsonPath("$.total").value(0));
  }

  @Test
  void childrenReturnTablePage() throws Exception {
    String ctr = jdbc.queryForObject(
        "SELECT \"NUM_CTR\" FROM \"VERSEMENT\" GROUP BY 1 ORDER BY count(*) DESC LIMIT 1", String.class);
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}/relations/{linkId}", RowId.encode(List.of(ctr)),
            "VERSEMENT(NUM_CTR)->CONTRAT").param("size", "5"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.columns").isNotEmpty())
        .andExpect(jsonPath("$.items.length()").value(org.hamcrest.Matchers.lessThanOrEqualTo(5)));
  }

  @Test
  void ficheHasBadgeWhenValueNotNull() throws Exception {
    jdbc.update("INSERT INTO \"PERSONNE\" (\"ID_PERSONNE\", \"NOM\", \"DT_DECES\") VALUES (700001, 'DEFUNT', DATE '2020-05-17')");
    jdbc.update("INSERT INTO \"PERSONNE\" (\"ID_PERSONNE\", \"NOM\") VALUES (700002, 'VIVANT')");
    try {
      mvc.perform(get("/api/v1/objets/PERSONNE/{id}", RowId.encode(List.of(700001L))))
          .andExpect(jsonPath("$.badge.text").value("Décédé le {value}"))
          .andExpect(jsonPath("$.badge.type").value("DATE"))
          .andExpect(jsonPath("$.badge.value").value("2020-05-17"));
      mvc.perform(get("/api/v1/objets/PERSONNE/{id}", RowId.encode(List.of(700002L))))
          .andExpect(jsonPath("$.badge").value(org.hamcrest.Matchers.nullValue()));
    } finally {
      jdbc.update("DELETE FROM \"PERSONNE\" WHERE \"ID_PERSONNE\" IN (700001, 700002)");
    }
  }

  @Test
  void objectsHaveCountsCentralFirst() throws Exception {
    mvc.perform(get("/api/v1/objets"))
        .andExpect(jsonPath("$[0].central").value(true))
        .andExpect(jsonPath("$[0].name").value("PERSONNE"))
        .andExpect(jsonPath("$[0].count").value(50))
        .andExpect(jsonPath("$[?(@.name=='CONTRAT')].count").value(
            jdbc.queryForObject("SELECT count(*) FROM \"CONTRAT\"", Long.class).intValue()));
  }

  @Test
  void unknownTableWithQIs404() throws Exception {
    mvc.perform(get("/api/v1/objets/NOPE").param("q", "x")).andExpect(status().isNotFound());
  }

  @Test
  void objectCountFailureYieldsNullCountNotError() {
    MetaModel m = MetaModelJson.read(modelFile);
    var ghost = new fr.portailgen.core.model.MetaTable("GHOST", "Fantome", List.of(
        new fr.portailgen.core.model.MetaColumn("ID", "ID", fr.portailgen.core.model.SqlType.INTEGER, "bigint",
            null, null, null, false, false)), List.of("ID"), List.of("ID"));
    var tables = new ArrayList<>(m.tables());
    tables.add(ghost);
    MetaModel withGhost = new MetaModel(m.source(), tables, m.links(), m.centralTable());
    var ctl = controller(withGhost, new RowRepository(jdbc, withGhost));
    var objs = ctl.objects();
    assertThat(objs).filteredOn(o -> o.name().equals("GHOST")).singleElement()
        .satisfies(o -> assertThat(o.count()).isNull());
    assertThat(objs).filteredOn(o -> !o.name().equals("GHOST")).allSatisfy(o -> assertThat(o.count()).isNotNull());
    // l'échec n'est pas mis en cache : la table apparue ensuite est comptée
    jdbc.execute("CREATE TABLE \"GHOST\" (\"ID\" bigint PRIMARY KEY)");
    try {
      assertThat(ctl.objects()).filteredOn(o -> o.name().equals("GHOST")).singleElement()
          .satisfies(o -> assertThat(o.count()).isEqualTo(0L));
    } finally {
      jdbc.execute("DROP TABLE \"GHOST\"");
    }
  }

  @Test
  void parentLinkCarriesTargetDisplayLabel() throws Exception {
    String ctr = jdbc.queryForObject("SELECT \"NUM_CTR\" FROM \"CONTRAT\" WHERE \"NUM_CTR\" <> 'ORPH/~% é' LIMIT 1",
        String.class);
    Long pers = jdbc.queryForObject("SELECT \"ASSURE_R_PERSONNE\" FROM \"CONTRAT\" WHERE \"NUM_CTR\" = ?",
        Long.class, ctr);
    String personDisplay = com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/v1/objets/PERSONNE/{id}",
        RowId.encode(List.of(pers)))).andReturn().getResponse().getContentAsString(), "$.display");
    assertThat(personDisplay).isNotBlank().isNotEqualTo(String.valueOf(pers));
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}", RowId.encode(List.of(ctr))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fields[?(@.name=='ASSURE_R_PERSONNE')].link.label").value(personDisplay));
  }

  @Test
  void parentLinkWithoutTargetRowHasNoLabel() throws Exception {
    mvc.perform(get("/api/v1/objets/CONTRAT/{id}", RowId.encode(List.of("ORPH/~% é"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fields[?(@.name=='ASSURE_R_PERSONNE')].link.id")
            .value(RowId.encode(List.of(987654321L))))
        .andExpect(jsonPath("$.fields[?(@.name=='ASSURE_R_PERSONNE')].link.label")
            .value(org.hamcrest.Matchers.contains(org.hamcrest.Matchers.nullValue())));
  }

  @Test
  void listFilterCapsTermsLikeSearch() {
    RowRepository mockRepo = org.mockito.Mockito.mock(RowRepository.class);
    org.mockito.Mockito.when(mockRepo.search(org.mockito.ArgumentMatchers.anyString(),
        org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.anyInt(),
        org.mockito.ArgumentMatchers.anyInt())).thenReturn(new Page<>(List.of(), 0, 20, 0));
    MetaModel m = MetaModelJson.read(modelFile);
    var ctl = controller(m, mockRepo);
    String many = String.join(" ", java.util.stream.IntStream.range(0, 5000).mapToObj(i -> "t" + i).toList());
    ctl.list("PERSONNE", 0, 20, many);
    @SuppressWarnings("unchecked")
    org.mockito.ArgumentCaptor<List<String>> terms = org.mockito.ArgumentCaptor.forClass(List.class);
    org.mockito.Mockito.verify(mockRepo).search(org.mockito.ArgumentMatchers.eq("PERSONNE"), terms.capture(),
        org.mockito.ArgumentMatchers.eq(0), org.mockito.ArgumentMatchers.eq(20));
    assertThat(terms.getValue()).hasSize(SearchService.MAX_TERMS);
  }

  @Test
  void listFilterWithHugeQueryIsNotAnError() throws Exception {
    String many = String.join(" ", java.util.stream.IntStream.range(0, 20000).mapToObj(i -> "t" + i).toList());
    mvc.perform(get("/api/v1/objets/PERSONNE").param("q", many))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0));
  }

  @Test
  void pointsEntreeEnTete() {
    MetaModel m = MetaModelJson.read(modelFile);
    MetaModel withEntries = new MetaModel(m.source(), m.tables(), m.links(), m.centralTable(), m.shortcuts(),
        m.seedHints(), List.of("CONTRAT", "PERSONNE"));
    var objs = controller(withEntries, new RowRepository(jdbc, withEntries)).objects();
    assertThat(objs).extracting(o -> o.name()).startsWith("CONTRAT", "PERSONNE");
    assertThat(objs).filteredOn(o -> o.entryPoint()).extracting(o -> o.name())
        .containsExactly("CONTRAT", "PERSONNE");
  }

  @Test
  void ficheTranscodee() {
    Map<String, Object> first = jdbc.queryForMap(
        "SELECT \"ID_PERSONNE\", \"NOM\" FROM \"PERSONNE\" ORDER BY \"ID_PERSONNE\" LIMIT 1");
    Long id = ((Number) first.get("ID_PERSONNE")).longValue();
    String nom = (String) first.get("NOM");
    MetaModel m = MetaModelJson.read(modelFile);
    var tables = m.tables().stream().map(t -> !t.name().equals("PERSONNE") ? t
        : new fr.portailgen.core.model.MetaTable(t.name(), t.label(), t.columns().stream()
            .map(c -> !c.name().equals("NOM") ? c : new fr.portailgen.core.model.MetaColumn(
                c.name(), c.label(), c.type(), c.nativeType(), c.length(), c.precision(), c.scale(),
                c.nullable(), c.hidden(), Map.of(nom, "Libellé nom"))).toList(), t.primaryKey(),
            t.displayColumns())).toList();
    MetaModel coded = new MetaModel(m.source(), tables, m.links(), m.centralTable());
    var fiche = controller(coded, new RowRepository(jdbc, coded)).fiche("PERSONNE", RowId.encode(List.of(id)));
    var f = fiche.fields().stream().filter(x -> x.name().equals("NOM")).findFirst().orElseThrow();
    assertThat(f.value()).isEqualTo(nom);
    assertThat(f.text()).isEqualTo("Libellé nom");
    assertThat(fiche.fields().stream().filter(x -> x.name().equals("PRENOM")).findFirst().orElseThrow().text())
        .isNull();
  }

  @Test
  void objectsAreSortedWithFrenchCollation() {
    MetaModel m = MetaModelJson.read(modelFile);
    var tables = m.tables().stream().map(t -> !t.name().equals("CONTRAT") ? t
        : new fr.portailgen.core.model.MetaTable(t.name(), "Échéance", t.columns(), t.primaryKey(),
            t.displayColumns(), t.listColumns(), t.searchColumns(), t.badge())).toList();
    MetaModel relabeled = new MetaModel(m.source(), tables, m.links(), m.centralTable());
    var ctl = controller(relabeled, new RowRepository(jdbc, relabeled));
    List<String> labels = ctl.objects().stream().map(o -> o.label()).toList();
    assertThat(labels.indexOf("Échéance")).isLessThan(labels.indexOf("Versement"));
    assertThat(labels.get(0)).isEqualTo("Personne");
  }
}
