package fr.portailgen.sioucs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Démo SIOUCS de bout en bout, contre la base de démonstration (port 5434) et le {@code metamodel.json} générés à la
 * main (voir CLAUDE.md). Opt-in : ignoré si l'un des deux manque, donc jamais exécuté en CI.
 */
@SpringBootTest(classes = SioucsPortalApplication.class)
@AutoConfigureMockMvc
class SioucsDemoIT {

  private static final Path METAMODEL = Path.of("../metamodel.json");
  private static final String JDBC_URL = "jdbc:postgresql://localhost:5434/sioucs";
  private static final long MAX_MS = 2000;
  private static final JsonMapper JSON = JsonMapper.builder().build();

  static String nom;
  static long souscription;

  @Autowired MockMvc mvc;

  @BeforeAll
  static void demoDisponible() {
    assumeTrue(Files.exists(METAMODEL), "metamodel.json SIOUCS absent : lancer analyse --mcd");
    try (Connection c = DriverManager.getConnection(JDBC_URL, "sioucs", "sioucs");
        Statement s = c.createStatement()) {
      try (ResultSet rs = s.executeQuery("SELECT \"PER_VNOM\" FROM \"PEPERSON\" ORDER BY \"PER_IIDE\" LIMIT 1")) {
        assumeTrue(rs.next(), "base SIOUCS vide : lancer seed");
        nom = rs.getString(1);
      }
      try (ResultSet rs = s.executeQuery("SELECT max(\"ADO_R_STI\") FROM \"CLADRROL\"")) {
        rs.next();
        souscription = rs.getLong(1);
      }
    } catch (SQLException e) {
      assumeTrue(false, "base SIOUCS injoignable sur 5434 : " + e.getMessage());
    }
  }

  private JsonNode call(String url) throws Exception {
    long start = System.nanoTime();
    String body = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse()
        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    long ms = (System.nanoTime() - start) / 1_000_000;
    assertThat(ms).as("durée de " + url).isLessThan(MAX_MS);
    return JSON.readTree(body);
  }

  private static JsonNode group(JsonNode search, String table) {
    for (JsonNode g : search.get("groups")) {
      if (g.get("table").asString().equals(table)) {
        return g;
      }
    }
    return null;
  }

  @Test
  void rechercheParNom() throws Exception {
    JsonNode r = call("/api/v1/recherche?q=" + java.net.URLEncoder.encode(nom, java.nio.charset.StandardCharsets.UTF_8));
    JsonNode personnes = group(r, "PEPERSON");
    assertThat(personnes).isNotNull();
    assertThat(personnes.get("total").asLong()).isPositive();
    assertThat(personnes.get("items")).isNotEmpty();
  }

  @Test
  void rechercheParNumeroDeSouscriptionPuisPersonnes() throws Exception {
    JsonNode r = call("/api/v1/recherche?q=" + souscription);
    JsonNode direct = r.get("direct");
    assertThat(direct.get("table").asString()).isEqualTo("CESTI");

    JsonNode relations = call("/api/v1/objets/CESTI/" + direct.get("id").asString() + "/relations");
    JsonNode first = relations.get(0);
    assertThat(first.get("direction").asString()).isEqualTo("SHORTCUT");
    assertThat(first.get("label").asString()).isEqualTo("Personnes");
    assertThat(first.get("count").asLong()).isPositive();
    call("/api/v1/objets/CESTI/" + direct.get("id").asString() + "/relations/" + first.get("linkId").asString());
  }

  @Test
  void personneSouscriptionsSansEtapeIntermediaire() throws Exception {
    JsonNode r = call("/api/v1/recherche?q=" + java.net.URLEncoder.encode(nom, java.nio.charset.StandardCharsets.UTF_8));
    String id = group(r, "PEPERSON").get("items").get(0).get("id").asString();
    call("/api/v1/objets/PEPERSON/" + id);
    JsonNode relations = call("/api/v1/objets/PEPERSON/" + id + "/relations");
    JsonNode first = relations.get(0);
    assertThat(first.get("direction").asString()).isEqualTo("SHORTCUT");
    assertThat(first.get("label").asString()).isEqualTo("Souscriptions");
    assertThat(first.get("count").asLong()).isPositive();
    for (JsonNode rel : relations) {
      assertThat(rel.get("direction").asString() + " " + rel.get("table").asString())
          .isNotEqualTo("CHILDREN CLADRROL");
    }
    call("/api/v1/objets/PEPERSON/" + id + "/relations/" + first.get("linkId").asString());
  }
}
