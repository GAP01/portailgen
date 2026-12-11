package fr.portailgen.api;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.api.dto.ObjectSummary;
import fr.portailgen.core.ddl.OracleDdlReader;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaModelJson;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.overrides.Overrides;
import fr.portailgen.core.overrides.OverridesMerger;
import fr.portailgen.core.seed.DemoSchemaWriter;
import fr.portailgen.core.seed.FakeDataGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
@SpringBootTest(classes = PortailContextSourceTest.TestApp.class)
class PortailContextSourceTest {

  @Configuration
  @EnableAutoConfiguration
  static class TestApp {
  }

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  static Path modelFile;
  static MetaModel modelA;

  @BeforeAll
  static void seed() throws Exception {
    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl(PG.getJdbcUrl());
    ds.setUser(PG.getUsername());
    ds.setPassword(PG.getPassword());
    var raw = new OracleDdlReader().read(Path.of("../../clients/demo/ddl/historique_assurance_vie.sql"));
    var detected = new Detector().detect(raw, "demo");
    modelA = new OverridesMerger().merge(detected, Overrides.read(Path.of("../../clients/demo/overrides.json")))
        .model();
    new DemoSchemaWriter().recreate(ds, modelA);
    new FakeDataGenerator().fill(ds, modelA, 50, 42L);
    modelFile = Files.createTempFile("metamodel", ".json");
    MetaModelJson.write(modelA, modelFile);
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url", PG::getJdbcUrl);
    r.add("spring.datasource.username", PG::getUsername);
    r.add("spring.datasource.password", PG::getPassword);
    r.add("portail.metamodel", () -> modelFile.toString());
  }

  @Autowired JdbcTemplate jdbc;
  @Autowired @Qualifier("portailSearchExecutor") ExecutorService searchExecutor;
  @Autowired ApplicationContext context;

  /** Modèle B : même schéma, libellé de CONTRAT changé. */
  private static MetaModel relabel(MetaModel m, String label) {
    List<MetaTable> tables = m.tables().stream().map(t -> !t.name().equals("CONTRAT") ? t
        : new MetaTable(t.name(), label, t.columns(), t.primaryKey(), t.displayColumns(), t.listColumns(),
            t.searchColumns(), t.badge())).toList();
    return new MetaModel(m.source(), tables, m.links(), m.centralTable());
  }

  private static String contratLabel(List<ObjectSummary> objects) {
    return objects.stream().filter(o -> o.name().equals("CONTRAT")).findFirst().orElseThrow().label();
  }

  @Test
  void remplacementEnCoursDeRequete() {
    var source = new SwappablePortailContextSource(PortailContext.of(modelA, jdbc, null, searchExecutor));
    var controller = new ObjetsController(source);
    assertThat(contratLabel(controller.objects())).isEqualTo(modelA.table("CONTRAT").orElseThrow().label());

    source.replace(PortailContext.of(relabel(modelA, "Contrat B"), jdbc, null, searchExecutor));
    List<ObjectSummary> after = controller.objects();
    assertThat(contratLabel(after)).isEqualTo("Contrat B");
    assertThat(after).allSatisfy(o -> assertThat(o.count()).isNotNull());
  }

  @Test
  void remplacementNeCassePasLaRecherche() throws Exception {
    var source = new SwappablePortailContextSource(PortailContext.of(modelA, jdbc, null, searchExecutor));
    var controller = new RechercheController(source);
    ExecutorService callers = Executors.newFixedThreadPool(20);
    try {
      List<Future<HttpStatus>> calls = new ArrayList<>();
      for (int i = 0; i < 20; i++) {
        calls.add(callers.submit(() -> HttpStatus.valueOf(controller.search("dupont", 5).getStatusCode().value())));
      }
      for (int i = 0; i < 5; i++) {
        source.replace(PortailContext.of(relabel(modelA, "Contrat " + i), jdbc, null, searchExecutor));
      }
      for (Future<HttpStatus> c : calls) {
        assertThat(c.get(30, TimeUnit.SECONDS)).isEqualTo(HttpStatus.OK);
      }
    } finally {
      callers.shutdownNow();
    }
    assertThat(searchExecutor.isShutdown()).as("exécuteur partagé jamais arrêté par un contexte").isFalse();
  }

  @Test
  void serviceSurExecuteurPartageNeLArretePas() {
    var ctx = PortailContext.of(modelA, jdbc, null, searchExecutor);
    ctx.search().close();
    assertThat(searchExecutor.isShutdown()).isFalse();
  }

  @Test
  void autoConfigurationFournitUneSourceFixeSansMasquerLExecuteurDeTaches() {
    PortailContextSource source = context.getBean(PortailContextSource.class);
    assertThat(source.current().model().tables()).hasSameSizeAs(modelA.tables());
    assertThat(source.current()).isSameAs(source.current());
    // l'exécuteur de recherche ne remplace pas l'exécuteur de tâches de Spring Boot
    assertThat(context.containsBean("applicationTaskExecutor")).isTrue();
  }
}
