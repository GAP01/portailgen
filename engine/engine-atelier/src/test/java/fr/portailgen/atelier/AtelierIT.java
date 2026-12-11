package fr.portailgen.atelier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import fr.portailgen.core.ddl.OracleDdlReader;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.overrides.Overrides;
import fr.portailgen.core.overrides.OverridesMerger;
import fr.portailgen.core.seed.DemoSchemaWriter;
import fr.portailgen.core.seed.FakeDataGenerator;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Testcontainers
@SpringBootTest(classes = AtelierApplication.class)
@AutoConfigureMockMvc
class AtelierIT {

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String DDL_SOURCE = "{\"source\": {\"type\": \"ddl\", \"path\": \"ddl/atelier.sql\"}}";

  /** Projet temporaire : {@code <racine>/clients/test}, DDL dans {@code <racine>/ddl/atelier.sql}. */
  static Path project;

  @BeforeAll
  static void prepare() throws Exception {
    Path root = Files.createTempDirectory("atelier");
    Path ddl = root.resolve("ddl/atelier.sql");
    Files.createDirectories(ddl.getParent());
    try (InputStream in = AtelierIT.class.getResourceAsStream("/ddl/atelier.sql")) {
      Files.copy(in, ddl);
    }
    project = root.resolve("clients/test");
    Path yml = project.resolve("backend/src/main/resources/application.yml");
    Files.createDirectories(yml.getParent());
    Files.writeString(yml, """
        spring:
          datasource:
            url: %s
            username: %s
            password: %s
        """.formatted(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()));
    Files.writeString(project.resolve("overrides.json"), "{\n  \"centralTable\": \"PERSONNE\"\n}\n");
    Files.writeString(project.resolve("atelier.json"), DDL_SOURCE);

    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl(PG.getJdbcUrl());
    ds.setUser(PG.getUsername());
    ds.setPassword(PG.getPassword());
    MetaModel model = new OverridesMerger()
        .merge(new Detector().detect(new OracleDdlReader().read(ddl), "test"), Overrides.empty()).model();
    new DemoSchemaWriter().recreate(ds, model);
    new FakeDataGenerator().fill(ds, model, 50, 42L);
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("atelier.projet", () -> project.toString());
  }

  @Autowired MockMvc mvc;

  private JsonNode getJson(String url) throws Exception {
    String body = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
    return JSON.readTree(body);
  }

  private void analyse() throws Exception {
    mvc.perform(post("/atelier/api/analyse").contentType(MediaType.APPLICATION_JSON).content(DDL_SOURCE))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tables").value(2))
        .andExpect(jsonPath("$.centralTable").value("PERSONNE"));
  }

  private void correct(String json) throws Exception {
    mvc.perform(put("/atelier/api/corrections").contentType(MediaType.APPLICATION_JSON).content(json))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.warnings").isArray());
  }

  private String firstId(String table) throws Exception {
    return getJson("/api/v1/objets/" + table + "?size=1").get("items").get(0).get("id").asString();
  }

  private String fieldLabel(String table, String column) throws Exception {
    JsonNode fiche = getJson("/api/v1/objets/" + table + "/" + firstId(table));
    for (JsonNode f : fiche.get("fields")) {
      if (f.get("name").asString().equals(column)) {
        return f.get("label").asString();
      }
    }
    throw new AssertionError("Champ absent : " + column);
  }

  @Test
  void analysePuisCorrectionVisibleImmediatement() throws Exception {
    analyse();
    correct("{\"type\":\"columnLabel\",\"table\":\"PERSONNE\",\"column\":\"NOM\",\"label\":\"Nom de famille\"}");

    assertThat(fieldLabel("PERSONNE", "NOM")).isEqualTo("Nom de famille");
    assertThat(Files.readString(project.resolve("overrides.json"))).contains("Nom de famille");
    assertThat(Files.readString(project.resolve("metamodel.json"))).contains("Nom de famille");
    assertThat(getJson("/atelier/api/tables/PERSONNE").findValues("detectedLabel")).isNotEmpty();
  }

  @Test
  void pointEntreeEtRecherche() throws Exception {
    analyse();
    correct("{\"type\":\"entryPoint\",\"table\":\"CONTRAT\",\"active\":false}");

    JsonNode objets = getJson("/api/v1/objets");
    long entries = 0;
    for (JsonNode o : objets) {
      if (o.get("entryPoint").asBoolean()) {
        entries++;
        assertThat(o.get("name").asString()).isEqualTo("PERSONNE");
      }
    }
    assertThat(entries).isEqualTo(1);
  }

  @Test
  void correctionInconnue() throws Exception {
    analyse();
    byte[] before = Files.readAllBytes(project.resolve("overrides.json"));

    mvc.perform(put("/atelier/api/corrections").contentType(MediaType.APPLICATION_JSON)
            .content("{\"type\":\"columnLabel\",\"table\":\"PERSONNE\",\"column\":\"FANTOME\",\"label\":\"X\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("FANTOME")));

    assertThat(Files.readAllBytes(project.resolve("overrides.json"))).isEqualTo(before);
  }

  @Test
  void correctionIllisible() throws Exception {
    byte[] before = Files.readAllBytes(project.resolve("overrides.json"));

    mvc.perform(put("/atelier/api/corrections").contentType(MediaType.APPLICATION_JSON)
            .content("{\"type\":\"inconnu\",\"table\":\"PERSONNE\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Correction illisible : ")));
    mvc.perform(put("/atelier/api/corrections").contentType(MediaType.APPLICATION_JSON).content("{pas du json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Correction illisible : ")));

    assertThat(Files.readAllBytes(project.resolve("overrides.json"))).isEqualTo(before);
  }

  @Test
  void importCsv() throws Exception {
    analyse();
    String csv = "table;colonne;libellé\nPERSONNE;PRENOM;Prénom usuel\nCONTRAT;;Contrats d'épargne\n"
        + "INCONNUE;X;Rien\n";

    mvc.perform(post("/atelier/api/import/apercu").contentType("text/csv;charset=UTF-8")
            .content(csv.getBytes(StandardCharsets.UTF_8)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.lignes").value(3))
        .andExpect(jsonPath("$.changements.length()").value(2))
        .andExpect(jsonPath("$.changements[0].table").value("PERSONNE"))
        .andExpect(jsonPath("$.changements[0].colonne").value("PRENOM"))
        .andExpect(jsonPath("$.changements[0].apres").value("Prénom usuel"))
        .andExpect(jsonPath("$.rejetees.length()").value(1));
    assertThat(Files.readString(project.resolve("overrides.json"))).doesNotContain("Prénom usuel");

    mvc.perform(post("/atelier/api/import").contentType("text/csv;charset=UTF-8")
            .content(csv.getBytes(StandardCharsets.UTF_8)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.warnings").isArray());

    assertThat(fieldLabel("PERSONNE", "PRENOM")).isEqualTo("Prénom usuel");
    JsonNode objets = getJson("/api/v1/objets");
    String contrat = null;
    for (JsonNode o : objets) {
      if (o.get("name").asString().equals("CONTRAT")) {
        contrat = o.get("label").asString();
      }
    }
    assertThat(contrat).isEqualTo("Contrats d'épargne");
  }

  @Test
  void importEnTextePlainRefuse() throws Exception {
    analyse();
    byte[] before = Files.readAllBytes(project.resolve("overrides.json"));
    String csv = "table;colonne;libellé\nPERSONNE;PRENOM;Piège\n";
    for (String url : new String[] {"/atelier/api/import", "/atelier/api/import/apercu"}) {
      mvc.perform(post(url).contentType("text/plain;charset=UTF-8").content(csv.getBytes(StandardCharsets.UTF_8)))
          .andExpect(status().isUnsupportedMediaType());
    }
    assertThat(Files.readAllBytes(project.resolve("overrides.json"))).isEqualTo(before);
  }

  @Test
  void origineEtrangereRefusee() throws Exception {
    analyse();
    byte[] before = Files.readAllBytes(project.resolve("overrides.json"));
    mvc.perform(put("/atelier/api/corrections").header("Origin", "http://evil.example")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"type\":\"tableLabel\",\"table\":\"PERSONNE\",\"label\":\"Piège\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Origine refusée")));
    mvc.perform(get("/api/v1/objets").header("Origin", "http://localhost:5191"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/atelier/api/projet").header("Host", "attaquant.example:8090"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Hôte refusé")));
    assertThat(Files.readAllBytes(project.resolve("overrides.json"))).isEqualTo(before);

    mvc.perform(get("/atelier/api/projet").header("Origin", "http://localhost:5190").header("Host", "127.0.0.1:8090"))
        .andExpect(status().isOk());
    mvc.perform(get("/api/v1/objets").header("Origin", "http://127.0.0.1:8090")).andExpect(status().isOk());
  }

  @Test
  void seedSansCorpsRefuseEtNonLance() throws Exception {
    analyse();
    awaitSeed();
    String before = getJson("/atelier/api/seed").toString();
    mvc.perform(post("/atelier/api/seed")).andExpect(status().is4xxClientError());
    mvc.perform(post("/atelier/api/seed").contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().is4xxClientError());
    mvc.perform(post("/atelier/api/seed").contentType("text/plain").content("{}"))
        .andExpect(status().isUnsupportedMediaType());
    assertThat(getJson("/atelier/api/seed").toString()).isEqualTo(before);
  }

  @Test
  void valeursDistinctes() throws Exception {
    analyse();
    JsonNode values = getJson("/atelier/api/tables/PERSONNE/colonnes/VILLE/valeurs");

    assertThat(values.size()).isBetween(1, 200);
    long previous = Long.MAX_VALUE;
    for (JsonNode v : values) {
      long count = v.get("count").asLong();
      assertThat(count).isLessThanOrEqualTo(previous);
      previous = count;
    }
    mvc.perform(get("/atelier/api/tables/PERSONNE/colonnes/FANTOME/valeurs"))
        .andExpect(status().isBadRequest());
  }

  private static PGSimpleDataSource ds() {
    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl(PG.getJdbcUrl());
    ds.setUser(PG.getUsername());
    ds.setPassword(PG.getPassword());
    return ds;
  }

  private long personneCount() throws Exception {
    try (var c = ds().getConnection(); var st = c.createStatement();
        var rs = st.executeQuery("SELECT count(*) FROM \"PERSONNE\"")) {
      rs.next();
      return rs.getLong(1);
    }
  }

  private JsonNode awaitSeed() throws Exception {
    for (int i = 0; i < 600; i++) {
      JsonNode s = getJson("/atelier/api/seed");
      if (!s.get("state").asString().equals("RUNNING")) {
        return s;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("Génération toujours en cours");
  }

  private void startSeed(String json) throws Exception {
    mvc.perform(post("/atelier/api/seed").contentType(MediaType.APPLICATION_JSON).content(json))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.state").value("RUNNING"));
  }

  @Test
  void seedRefuseSansForce() throws Exception {
    analyse();
    try (var c = ds().getConnection(); var st = c.createStatement()) {
      st.execute("DROP TABLE \"portailgen_demo\"");
    }
    try {
      long before = personneCount();
      startSeed("{\"rows\": 7}");
      JsonNode s = awaitSeed();

      assertThat(s.get("state").asString()).isEqualTo("REFUSED");
      assertThat(s.get("message").asString()).contains("Écraser quand même").contains("PERSONNE")
          .doesNotContain("--force");
      assertThat(personneCount()).isEqualTo(before);
    } finally {
      try (var c = ds().getConnection(); var st = c.createStatement()) {
        st.execute("CREATE TABLE IF NOT EXISTS \"portailgen_demo\" (created_at timestamp DEFAULT now())");
      }
    }
  }

  @Test
  void seedTermine() throws Exception {
    analyse();
    startSeed("{\"rows\": 50, \"seed\": 7}");
    JsonNode s = awaitSeed();

    assertThat(s.get("state").asString()).isEqualTo("DONE");
    assertThat(s.get("message").asString()).contains("50 lignes");
    long count = -1;
    for (JsonNode o : getJson("/api/v1/objets")) {
      if (o.get("name").asString().equals("PERSONNE")) {
        count = o.get("count").asLong();
      }
    }
    assertThat(count).isEqualTo(50);
  }

  @Test
  void seedConcurrent() throws Exception {
    analyse();
    startSeed("{\"rows\": 20000}");
    mvc.perform(post("/atelier/api/seed").contentType(MediaType.APPLICATION_JSON).content("{\"rows\": 5}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").exists());

    try {
      assertThat(awaitSeed().get("state").asString()).isEqualTo("DONE");
    } finally {
      startSeed("{\"rows\": 50}");
      awaitSeed();
    }
  }

  @Test
  void projet() throws Exception {
    JsonNode p = getJson("/atelier/api/projet");
    assertThat(p.get("nom").asString()).isEqualTo("test");
    assertThat(p.get("source").get("type").asString()).isEqualTo("ddl");
    assertThat(p.get("base").asString()).isEqualTo(PG.getJdbcUrl());
    // atelier.json désigne un DDL lisible : analyse automatique au démarrage
    assertThat(p.get("etat").asString()).isEqualTo("analyse");
    assertThat(p.get("bilan").get("tables").asInt()).isEqualTo(2);
  }
}
