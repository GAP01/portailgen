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
}
