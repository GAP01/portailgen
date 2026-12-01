package fr.portailgen.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaModelJson;
import fr.portailgen.core.model.MetaSeedHints;
import fr.portailgen.core.model.MetaShortcut;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.SqlType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
@SpringBootTest(classes = ShortcutApiTest.TestApp.class)
@AutoConfigureMockMvc
class ShortcutApiTest {

  @Configuration
  @EnableAutoConfiguration
  static class TestApp {
  }

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  static final String SC = MetaShortcut.idOf("P", "V", "V_R_P", "V_R_C");

  static Path modelFile;
  static MetaModel withShortcut;

  private static MetaColumn col(String n, SqlType t) {
    return new MetaColumn(n, n, t, "X", null, null, null, true, false);
  }

  private static MetaLink link(String from, String col, String to) {
    return new MetaLink(MetaLink.idOf(from, List.of(col), to), from, List.of(col), to, List.of("ID"),
        LinkKind.REFERENCE, LinkSource.NAMING_CONVENTION, 0.9);
  }

  @BeforeAll
  static void setup() throws Exception {
    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl(PG.getJdbcUrl());
    ds.setUser(PG.getUsername());
    ds.setPassword(PG.getPassword());
    var jdbc = new JdbcTemplate(ds);
    jdbc.execute("CREATE TABLE \"P\" (\"ID\" INTEGER PRIMARY KEY)");
    jdbc.execute("CREATE TABLE \"C\" (\"ID\" INTEGER PRIMARY KEY, \"NUM\" VARCHAR(20))");
    jdbc.execute("CREATE TABLE \"V\" (\"ID\" INTEGER PRIMARY KEY, \"V_R_P\" INTEGER, \"V_R_C\" INTEGER,"
        + " \"V_DDEB\" DATE)");
    jdbc.update("INSERT INTO \"P\" VALUES (1), (2)");
    jdbc.update("INSERT INTO \"C\" VALUES (1, 'C-1'), (2, 'C-2')");
    jdbc.update("INSERT INTO \"V\" VALUES (1, 1, 1, DATE '2020-01-01'), (2, 1, 1, DATE '2021-02-02'),"
        + " (3, 1, 2, DATE '2022-03-03'), (4, 1, NULL, DATE '2023-04-04'), (5, 1, 99, DATE '2024-05-05')");
    MetaTable p = new MetaTable("P", "Personne", List.of(col("ID", SqlType.INTEGER)), List.of("ID"), List.of("ID"));
    MetaTable c = new MetaTable("C", "Contrat", List.of(col("ID", SqlType.INTEGER), col("NUM", SqlType.STRING)),
        List.of("ID"), List.of("NUM"));
    MetaTable v = new MetaTable("V", "Rôle", List.of(col("ID", SqlType.INTEGER), col("V_R_P", SqlType.INTEGER),
        col("V_R_C", SqlType.INTEGER), col("V_DDEB", SqlType.DATE)), List.of("ID"), List.of("ID"));
    List<MetaLink> links = List.of(link("V", "V_R_P", "P"), link("V", "V_R_C", "C"));
    withShortcut = new MetaModel("test", List.of(p, c, v), links, "P",
        List.of(new MetaShortcut(SC, "P", "V", "V_R_P", "V_R_C", "C", "Contrats", List.of("V_DDEB"))),
        MetaSeedHints.empty());
    modelFile = Files.createTempFile("metamodel-shortcut", ".json");
    MetaModelJson.write(withShortcut, modelFile);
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

  private static String id(long n) {
    return RowId.encode(List.of(n));
  }

  private String shortcutUrl(String table, long n) {
    return "/api/v1/objets/" + table + "/" + id(n) + "/relations/{linkId}";
  }

  @Test
  void relationsContiennentLeRaccourciEnTete() throws Exception {
    mvc.perform(get("/api/v1/objets/P/{id}/relations", id(1)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].direction").value("SHORTCUT"))
        .andExpect(jsonPath("$[0].table").value("C"))
        .andExpect(jsonPath("$[0].label").value("Contrats"))
        .andExpect(jsonPath("$[0].linkId").value(SC))
        .andExpect(jsonPath("$[0].count").value(3))
        .andExpect(jsonPath("$[?(@.direction=='CHILDREN' && @.table=='V')]").isEmpty());
  }

  @Test
  void pageDuRaccourci() throws Exception {
    mvc.perform(get(shortcutUrl("P", 1), SC))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(3))
        .andExpect(jsonPath("$.items.length()").value(3))
        .andExpect(jsonPath("$.items[0].id").value(id(1)))
        .andExpect(jsonPath("$.items[1].id").value(id(1)))
        .andExpect(jsonPath("$.items[2].id").value(id(2)))
        .andExpect(jsonPath("$.columns[0].name").value("via:V_DDEB"))
        .andExpect(jsonPath("$.columns[1].name").value("NUM"))
        .andExpect(jsonPath("$.items[0].values[0].value").value("2020-01-01"))
        .andExpect(jsonPath("$.items[1].values[0].value").value("2021-02-02"))
        .andExpect(jsonPath("$.items[0].values[0].link").doesNotExist())
        .andExpect(jsonPath("$.items[0].values[1].value").value("C-1"));
  }

  @Test
  void compteEgalTotal() throws Exception {
    mvc.perform(get("/api/v1/objets/P/{id}/relations", id(1)))
        .andExpect(jsonPath("$[0].count").value(3));
    mvc.perform(get(shortcutUrl("P", 1), SC)).andExpect(jsonPath("$.total").value(3));
  }

  @Test
  void p2SansLigne() throws Exception {
    mvc.perform(get("/api/v1/objets/P/{id}/relations", id(2)))
        .andExpect(jsonPath("$[0].count").value(0));
    mvc.perform(get(shortcutUrl("P", 2), SC))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(0))
        .andExpect(jsonPath("$.items.length()").value(0));
  }

  @Test
  void raccourciDUneAutreTable() throws Exception {
    mvc.perform(get(shortcutUrl("C", 1), SC)).andExpect(status().isNotFound());
  }

  @Test
  void pagination() throws Exception {
    mvc.perform(get(shortcutUrl("P", 1) + "?size=2&page=0", SC))
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.total").value(3));
    mvc.perform(get(shortcutUrl("P", 1) + "?size=2&page=1", SC))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].id").value(id(2)));
  }

  @Test
  void ancienModeleSansRaccourcis() throws Exception {
    MetaModel old = new MetaModel("test", withShortcut.tables(), withShortcut.links(), "P");
    var controller = new ObjetsController(old, new RowRepository(jdbc, old), new TablePages(old));
    var standalone = MockMvcBuilders.standaloneSetup(controller).build();
    String body = standalone.perform(get("/api/v1/objets/P/{id}/relations", id(1)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.direction=='SHORTCUT')]").isEmpty())
        .andExpect(jsonPath("$[?(@.direction=='CHILDREN' && @.table=='V')].count").value(5))
        .andReturn().getResponse().getContentAsString();
    assertThat(body).doesNotContain("SHORTCUT");
  }
}
