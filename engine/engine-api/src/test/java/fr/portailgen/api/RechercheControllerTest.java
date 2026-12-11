package fr.portailgen.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import fr.portailgen.api.dto.SearchGroup;
import fr.portailgen.api.dto.SearchResponse;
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
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
@SpringBootTest(classes = RechercheControllerTest.TestApp.class)
@AutoConfigureMockMvc
class RechercheControllerTest {

  @Configuration
  @EnableAutoConfiguration
  static class TestApp {
  }

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  static Path modelFile;
  static MetaModel model;

  @BeforeAll
  static void seed() throws Exception {
    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl(PG.getJdbcUrl());
    ds.setUser(PG.getUsername());
    ds.setPassword(PG.getPassword());
    var raw = new OracleDdlReader().read(Path.of("../../clients/demo/ddl/historique_assurance_vie.sql"));
    var detected = new Detector().detect(raw, "demo");
    model = new OverridesMerger().merge(detected, Overrides.read(Path.of("../../clients/demo/overrides.json")))
        .model();
    new DemoSchemaWriter().recreate(ds, model);
    new FakeDataGenerator().fill(ds, model, 50, 42L);
    var jdbc = new JdbcTemplate(ds);
    jdbc.update("INSERT INTO \"PERSONNE\" (\"ID_PERSONNE\", \"NOM\", \"PRENOM\") VALUES (900001, 'Zorglubaux', 'Ida')");
    jdbc.update("INSERT INTO \"CONTRAT\" (\"NUM_CTR\", \"ASSURE_R_PERSONNE\") VALUES ('EXACT-7', 900001)");
    // bénéficiaires sans contrat (clé étrangère retirée dans la base de test) : lignes isolées sur clé composite
    jdbc.update("ALTER TABLE \"BENEFICIAIRE\" DROP CONSTRAINT \"FK_1_BENEFICIAIRE\"");
    jdbc.update("INSERT INTO \"BENEFICIAIRE\" (\"NUM_CTR\", \"NUM_ORDRE\") VALUES ('EXACT-7', 1)");
    jdbc.update("INSERT INTO \"BENEFICIAIRE\" (\"NUM_CTR\", \"NUM_ORDRE\") VALUES ('ONLYBEN-9', 1)");
    jdbc.update("INSERT INTO \"BENEFICIAIRE\" (\"NUM_CTR\", \"NUM_ORDRE\") VALUES ('ONLYBEN-9', 2)");
    jdbc.update("INSERT INTO \"BENEFICIAIRE\" (\"NUM_CTR\", \"NUM_ORDRE\") VALUES ('SOLOBEN-3', 1)");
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
  @Autowired PortailContextSource source;
  TablePages pages;

  @BeforeEach
  void contextPages() {
    pages = source.current().pages();
  }

  @Test
  void groupsByTypeCentralFirst() throws Exception {
    String nom = jdbc.queryForObject("SELECT \"NOM\" FROM \"PERSONNE\" WHERE \"ID_PERSONNE\" < 900000 LIMIT 1",
        String.class);
    mvc.perform(get("/api/v1/recherche").param("q", nom))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.q").value(nom))
        .andExpect(jsonPath("$.groups[0].table").value("PERSONNE"))
        .andExpect(jsonPath("$.groups[0].label").exists())
        .andExpect(jsonPath("$.groups[0].incomplete").value(false))
        .andExpect(jsonPath("$.groups[0].total").value(org.hamcrest.Matchers.greaterThan(0)))
        .andExpect(jsonPath("$.groups[0].items.length()").value(org.hamcrest.Matchers.lessThanOrEqualTo(5)))
        .andExpect(jsonPath("$.groups[*].columns").isNotEmpty())
        .andExpect(jsonPath("$.groups[?(@.table=='JOURNAL_EDITION')]").isEmpty());
  }

  @Test
  void directOnUniqueResult() throws Exception {
    mvc.perform(get("/api/v1/recherche").param("q", "zorglubaux"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.direct.table").value("PERSONNE"))
        .andExpect(jsonPath("$.direct.id").value(RowId.encode(List.of(900001L))));
  }

  @Test
  void directOnExactSingleColumnKey() throws Exception {
    mvc.perform(get("/api/v1/recherche").param("q", "exact-7"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.groups[?(@.table=='BENEFICIAIRE')]").isNotEmpty())
        .andExpect(jsonPath("$.direct.table").value("CONTRAT"))
        .andExpect(jsonPath("$.direct.id").value(RowId.encode(List.of("EXACT-7"))));
  }

  @Test
  void noDirectForCompositeKeyOnly() throws Exception {
    // deux lignes sur une clé composite : ni unique au total, ni clé exacte à une colonne
    mvc.perform(get("/api/v1/recherche").param("q", "ONLYBEN-9"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.groups[0].table").value("BENEFICIAIRE"))
        .andExpect(jsonPath("$.groups[0].total").value(2))
        .andExpect(jsonPath("$.direct").doesNotExist());
    // unique au total : ouverture directe, même sur clé composite
    mvc.perform(get("/api/v1/recherche").param("q", "SOLOBEN-3"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.direct.table").value("BENEFICIAIRE"))
        .andExpect(jsonPath("$.direct.id").value(RowId.encode(List.of("SOLOBEN-3", 1))));
  }

  @Test
  void tooShortQueryIs400() throws Exception {
    mvc.perform(get("/api/v1/recherche").param("q", " a "))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Saisissez au moins 2 caractères."));
    mvc.perform(get("/api/v1/recherche")).andExpect(status().isBadRequest());
  }

  @Test
  void parTypeIsClamped() throws Exception {
    mvc.perform(get("/api/v1/recherche").param("q", "ar").param("parType", "500"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.groups[?(@.items.length() > 0)]").isNotEmpty())
        .andExpect(jsonPath("$.groups[*].items.length()").value(org.hamcrest.Matchers.everyItem(
            org.hamcrest.Matchers.lessThanOrEqualTo(20))));
    // une recherche à fort volume : le défaut est 5
    mvc.perform(get("/api/v1/recherche").param("q", "ar"))
        .andExpect(jsonPath("$.groups[?(@.items.length() > 0)]").isNotEmpty())
        .andExpect(jsonPath("$.groups[*].items.length()").value(org.hamcrest.Matchers.everyItem(
            org.hamcrest.Matchers.lessThanOrEqualTo(5))));
  }

  @Test
  void searchSkipsTablesWithoutSearchColumns() {
    RowRepository mockRepo = mock(RowRepository.class);
    when(mockRepo.search(anyString(), anyList(), anyInt(), anyInt())).thenReturn(new Page<>(List.of(), 0, 5, 0));
    MetaTable journal = model.table("JOURNAL_EDITION").orElseThrow();
    MetaTable noSearch = new MetaTable(journal.name(), journal.label(), journal.columns(), journal.primaryKey(),
        journal.displayColumns(), journal.listColumns(), List.of(), null);
    MetaModel modified = new MetaModel(model.source(),
        model.tables().stream().map(t -> t.name().equals("JOURNAL_EDITION") ? noSearch : t).toList(),
        model.links(), model.centralTable());
    try (SearchService svc = new SearchService(modified, mockRepo, new TablePages(modified), Duration.ofSeconds(2))) {
      SearchResponse r = svc.search("dupont", 5);
      assertThat(r.groups()).isEmpty();
    }
    verify(mockRepo, never()).search(eq("JOURNAL_EDITION"), anyList(), anyInt(), anyInt());
  }

  @Test
  void rechercheLimiteeAuxPointsEntree() {
    RowRepository mockRepo = mock(RowRepository.class);
    when(mockRepo.search(anyString(), anyList(), anyInt(), anyInt())).thenReturn(new Page<>(List.of(), 0, 5, 1));
    MetaModel limited = new MetaModel(model.source(), model.tables(), model.links(), model.centralTable(),
        model.shortcuts(), model.seedHints(), List.of("PERSONNE"));
    try (SearchService svc = new SearchService(limited, mockRepo, new TablePages(limited), Duration.ofSeconds(2))) {
      SearchResponse r = svc.search("dupont", 5);
      assertThat(r.groups()).extracting(SearchGroup::table).containsExactly("PERSONNE");
    }
    verify(mockRepo, never()).search(eq("ADRESSE"), anyList(), anyInt(), anyInt());
  }

  @Test
  void timeoutMarksGroupIncomplete() throws Exception {
    RowRepository slow = mock(RowRepository.class);
    when(slow.search(anyString(), anyList(), anyInt(), anyInt())).thenAnswer(inv -> {
      Thread.sleep(30_000); // interrompu par Future.cancel(true) ou la fermeture du service
      return new Page<>(List.of(), 0, 5, 0);
    });
    try (SearchService svc = new SearchService(model, slow, pages, Duration.ofMillis(50))) {
      var ctx = new PortailContext(model, slow, pages, svc);
      MockMvc local = MockMvcBuilders.standaloneSetup(new RechercheController(PortailContextSource.fixed(ctx)))
          .build();
      long t0 = System.nanoTime();
      local.perform(get("/api/v1/recherche").param("q", "dupont"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.groups[0].incomplete").value(true))
          .andExpect(jsonPath("$.groups[0].total").value(0))
          .andExpect(jsonPath("$.groups[0].items").isEmpty())
          .andExpect(jsonPath("$.direct").doesNotExist());
      // délai borné globalement, pas multiplié par le nombre de tables
      assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(5));
    }
  }

  @Test
  void failingTableMarksGroupIncompleteWithoutFailingSearch() {
    RowRepository broken = mock(RowRepository.class);
    when(broken.search(anyString(), anyList(), anyInt(), anyInt()))
        .thenThrow(new org.springframework.jdbc.BadSqlGrammarException("x", "y", new java.sql.SQLException("boom")));
    try (SearchService svc = new SearchService(model, broken, pages, Duration.ofSeconds(2))) {
      SearchResponse r = svc.search("dupont", 5);
      assertThat(r.groups()).isNotEmpty().allMatch(g -> g.incomplete() && g.items().isEmpty());
      assertThat(r.direct()).isNull();
    }
  }

  @Test
  void manyTermsAreCapped() {
    RowRepository mockRepo = mock(RowRepository.class);
    when(mockRepo.search(anyString(), anyList(), anyInt(), anyInt())).thenAnswer(inv -> {
      assertThat(inv.<List<String>>getArgument(1)).hasSize(SearchService.MAX_TERMS);
      return new Page<Map<String, Object>>(List.of(), 0, 5, 0);
    });
    try (SearchService svc = new SearchService(model, mockRepo, pages, Duration.ofSeconds(2))) {
      SearchResponse r = svc.search("a1 b2 c3 d4 e5 f6 g7 h8 i9 j10 k11 l12", 5);
      assertThat(r.groups()).isEmpty();
    }
  }

  @Test
  void interruptedCallerGetsIncompleteGroupsNotAnError() {
    RowRepository slow = mock(RowRepository.class);
    when(slow.search(anyString(), anyList(), anyInt(), anyInt())).thenAnswer(inv -> {
      Thread.sleep(30_000);
      return new Page<>(List.of(), 0, 5, 0);
    });
    try (SearchService svc = new SearchService(model, slow, pages, Duration.ofSeconds(10))) {
      Thread.currentThread().interrupt();
      SearchResponse r = svc.search("dupont", 5);
      assertThat(Thread.interrupted()).as("indicateur d'interruption restauré").isTrue();
      assertThat(r.groups()).isNotEmpty().allMatch(g -> g.incomplete() && g.items().isEmpty());
      assertThat(r.direct()).isNull();
    }
  }

  @Test
  void concurrentSearchesDoNotStarveEachOther() throws Exception {
    long searchable = model.tables().stream().filter(t -> !t.searchColumns().isEmpty()).count();
    assertThat(searchable).as("assez de tables pour saturer l'ancien pool de 4 fils").isGreaterThanOrEqualTo(4);
    RowRepository steady = mock(RowRepository.class);
    when(steady.search(anyString(), anyList(), anyInt(), anyInt())).thenAnswer(inv -> {
      Thread.sleep(100); // chaque table répond bien avant son délai de 400 ms
      return new Page<Map<String, Object>>(List.of(), 0, 5, 0);
    });
    try (SearchService svc = new SearchService(model, steady, pages, Duration.ofMillis(400))) {
      var pool = java.util.concurrent.Executors.newFixedThreadPool(3);
      try {
        List<java.util.concurrent.Future<SearchResponse>> calls = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
          calls.add(pool.submit(() -> svc.search("dupont", 5)));
        }
        for (var c : calls) {
          SearchResponse r = c.get(10, java.util.concurrent.TimeUnit.SECONDS);
          assertThat(r.groups()).as("aucun groupe incomplet").isEmpty();
        }
      } finally {
        pool.shutdownNow();
      }
    }
  }

  @Test
  void tableDeadlineCountsFromTaskStartWithinGlobalBound() throws Exception {
    RowRepository slow = mock(RowRepository.class);
    when(slow.search(anyString(), anyList(), anyInt(), anyInt())).thenAnswer(inv -> {
      Thread.sleep(30_000);
      return new Page<Map<String, Object>>(List.of(), 0, 5, 0);
    });
    // un seul fil : les tables attendent leur tour ; la réponse reste bornée au délai par table plus une marge
    try (SearchService svc = new SearchService(model, slow, pages, Duration.ofMillis(300), 1)) {
      long t0 = System.nanoTime();
      SearchResponse r = svc.search("dupont", 5);
      Duration took = Duration.ofNanos(System.nanoTime() - t0);
      assertThat(r.groups()).isNotEmpty().allMatch(SearchGroup::incomplete);
      assertThat(took).isGreaterThanOrEqualTo(Duration.ofMillis(300)).isLessThan(Duration.ofMillis(300 + 60 + 250));
    }
  }

  @Test
  void searchThreadsFollowJdbcPoolSize() {
    var h = new com.zaxxer.hikari.HikariDataSource();
    try {
      h.setMaximumPoolSize(10);
      assertThat(PortailAutoConfiguration.searchThreads(h)).isEqualTo(8);
      h.setMaximumPoolSize(40);
      assertThat(PortailAutoConfiguration.searchThreads(h)).isEqualTo(SearchService.MAX_THREADS);
      h.setMaximumPoolSize(2);
      assertThat(PortailAutoConfiguration.searchThreads(h)).isEqualTo(1);
    } finally {
      h.close();
    }
    assertThat(PortailAutoConfiguration.searchThreads(new PGSimpleDataSource()))
        .isEqualTo(SearchService.DEFAULT_THREADS);
  }
}
