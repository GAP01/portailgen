package fr.portailgen.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.portailgen.core.ddl.OracleDdlReader;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.overrides.Overrides;
import fr.portailgen.core.overrides.OverridesMerger;
import fr.portailgen.core.seed.DemoSchemaWriter;
import fr.portailgen.core.seed.FakeDataGenerator;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class RowRepositoryTest {

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  static JdbcTemplate jdbc;
  static MetaModel model;
  static RowRepository repo;

  @BeforeAll
  static void setup() {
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
    jdbc = new JdbcTemplate(ds);
    repo = new RowRepository(jdbc, model);
  }

  @Test
  void findsByCompositeKey() {
    Map<String, Object> any = jdbc.queryForMap("SELECT \"NUM_CTR\", \"NUM_ORDRE\" FROM \"BENEFICIAIRE\" LIMIT 1");
    var pk = List.of(any.get("NUM_CTR").toString(), any.get("NUM_ORDRE").toString());
    var row = repo.findById("BENEFICIAIRE", RowId.decode(RowId.encode(List.of(pk.get(0), pk.get(1)))));
    assertThat(row).isPresent();
    assertThat(row.get()).containsEntry("NUM_CTR", any.get("NUM_CTR"));
    assertThat(repo.findById("BENEFICIAIRE", List.of(pk.get(0), "99999"))).isEmpty();
    assertThat(repo.findById("BENEFICIAIRE", List.of(pk.get(0)))).isEmpty();
  }

  @Test
  void childrenOfContrat() {
    String ctr = jdbc.queryForObject(
        "SELECT \"NUM_CTR\" FROM \"VERSEMENT\" GROUP BY 1 ORDER BY count(*) DESC LIMIT 1", String.class);
    String linkId = "VERSEMENT(NUM_CTR)->CONTRAT";
    long n = repo.countChildren("CONTRAT", List.of(ctr), linkId);
    assertThat(n).isPositive();
    var page = repo.children("CONTRAT", List.of(ctr), linkId, 0, 20);
    assertThat(page.total()).isEqualTo(n);
    assertThat(page.items()).hasSize((int) Math.min(n, 20));
    assertThat(page.items()).allSatisfy(r -> assertThat(r).containsEntry("NUM_CTR", ctr));
  }

  @Test
  void childrenWithWrongParentTableOrLinkThrows() {
    assertThatThrownBy(() -> repo.children("PERSONNE", List.of("1"), "VERSEMENT(NUM_CTR)->CONTRAT", 0, 20))
        .isInstanceOf(UnknownObjectException.class);
    assertThatThrownBy(() -> repo.children("CONTRAT", List.of("x"), "nope", 0, 20))
        .isInstanceOf(UnknownObjectException.class);
  }

  @Test
  void unknownTableThrows() {
    assertThatThrownBy(() -> repo.findById("pg_user", List.of("1"))).isInstanceOf(UnknownObjectException.class);
    assertThatThrownBy(() -> repo.page("pg_user", 0, 20)).isInstanceOf(UnknownObjectException.class);
  }

  @Test
  void badKeyValueIsEmpty() {
    assertThat(repo.findById("PERSONNE", List.of("abc"))).isEmpty();
  }

  @Test
  void tableWithoutPkPages() {
    var page = repo.page("JOURNAL_EDITION", 0, 20);
    assertThat(page.items()).isNotEmpty();
    assertThat(page.total()).isEqualTo(jdbc.queryForObject("SELECT count(*) FROM \"JOURNAL_EDITION\"", Long.class));
    assertThat(repo.findById("JOURNAL_EDITION", List.of("1"))).isEmpty();
  }

  @Test
  void specialCharactersInKeyRoundTrip() {
    String key = "CTR/2024~01 %é";
    jdbc.update("INSERT INTO \"CONTRAT\" (\"NUM_CTR\", \"ASSURE_R_PERSONNE\") VALUES (?, 1)", key);
    jdbc.update("INSERT INTO \"VERSEMENT\" (\"ID_VERS\", \"NUM_CTR\") VALUES (900001, ?)", key);
    try {
      var row = repo.findById("CONTRAT", RowId.decode(RowId.encode(List.<Object>of(key))));
      assertThat(row).isPresent();
      assertThat(row.get()).containsEntry("NUM_CTR", key);
      String linkId = "VERSEMENT(NUM_CTR)->CONTRAT";
      assertThat(repo.countChildren("CONTRAT", List.of(key), linkId)).isEqualTo(1);
      assertThat(repo.children("CONTRAT", List.of(key), linkId, 0, 20).items()).hasSize(1);
    } finally {
      jdbc.update("DELETE FROM \"VERSEMENT\" WHERE \"ID_VERS\" = 900001");
      jdbc.update("DELETE FROM \"CONTRAT\" WHERE \"NUM_CTR\" = ?", key);
    }
  }

  @Test
  void timestampKeyRoundTrips() {
    jdbc.execute("CREATE TABLE \"TS_T\" (\"K\" timestamp PRIMARY KEY, \"V\" varchar(10))");
    try {
      jdbc.update("INSERT INTO \"TS_T\" VALUES (timestamp '2024-01-01 10:00:00', 'x')");
      var col = new fr.portailgen.core.model.MetaColumn("K", "K", fr.portailgen.core.model.SqlType.TIMESTAMP,
          "timestamp", null, null, null, false, false);
      var v = new fr.portailgen.core.model.MetaColumn("V", "V", fr.portailgen.core.model.SqlType.STRING,
          "varchar", null, null, null, true, false);
      var t = new fr.portailgen.core.model.MetaTable("TS_T", "T", List.of(col, v), List.of("K"), List.of());
      var r = new RowRepository(jdbc, new MetaModel("x", List.of(t), List.of(), "TS_T"));
      Object k = r.page("TS_T", 0, 10).items().get(0).get("K");
      assertThat(r.findById("TS_T", RowId.decode(RowId.encode(List.of(k))))).isPresent();
      assertThat(r.findById("TS_T", List.of("2024-01-01 10:00:00.0"))).isPresent();
    } finally {
      jdbc.execute("DROP TABLE \"TS_T\"");
    }
  }

  @Test
  void linkBetweenDifferentSqlTypesDoesNotRaiseSqlError() {
    jdbc.execute("CREATE TABLE \"MX_P\" (\"ID\" bigint PRIMARY KEY)");
    jdbc.execute("CREATE TABLE \"MX_C\" (\"ID\" bigint PRIMARY KEY, \"REF\" varchar(10))");
    try {
      jdbc.update("INSERT INTO \"MX_P\" VALUES (7)");
      jdbc.update("INSERT INTO \"MX_C\" VALUES (1, '7'), (2, '8')");
      var st = fr.portailgen.core.model.SqlType.STRING;
      var in = fr.portailgen.core.model.SqlType.INTEGER;
      var pId = new fr.portailgen.core.model.MetaColumn("ID", "ID", in, "bigint", null, null, null, false, false);
      var cId = new fr.portailgen.core.model.MetaColumn("ID", "ID", in, "bigint", null, null, null, false, false);
      var cRef = new fr.portailgen.core.model.MetaColumn("REF", "REF", st, "varchar", null, null, null, true, false);
      var p = new fr.portailgen.core.model.MetaTable("MX_P", "P", List.of(pId), List.of("ID"), List.of());
      var c = new fr.portailgen.core.model.MetaTable("MX_C", "C", List.of(cId, cRef), List.of("ID"), List.of());
      var link = new fr.portailgen.core.model.MetaLink("MX_C(REF)->MX_P", "MX_C", List.of("REF"), "MX_P",
          List.of("ID"), fr.portailgen.core.model.LinkKind.REFERENCE,
          fr.portailgen.core.model.LinkSource.NAMING_CONVENTION, 0.9);
      var r = new RowRepository(jdbc, new MetaModel("x", List.of(p, c), List.of(link), "MX_P"));
      assertThat(r.countChildren("MX_P", List.of("7"), link.id())).isEqualTo(1);
      assertThat(r.children("MX_P", List.of("7"), link.id(), 0, 20).items()).hasSize(1);
    } finally {
      jdbc.execute("DROP TABLE \"MX_C\"");
      jdbc.execute("DROP TABLE \"MX_P\"");
    }
  }

  @Test
  void personnePagination() {
    var p = repo.page("PERSONNE", 1, 20);
    assertThat(p.total()).isEqualTo(50);
    assertThat(p.items()).hasSize(20);
    assertThat(repo.page("PERSONNE", 2, 20).items()).hasSize(10);
  }

  @Test
  void tableWithNoSelectableColumnIsEmptyPageNotError() {
    var h = new fr.portailgen.core.model.MetaColumn("X", "X", fr.portailgen.core.model.SqlType.STRING, "text",
        null, null, null, true, true);
    var t = new fr.portailgen.core.model.MetaTable("JOURNAL_EDITION", "J", List.of(h), List.of(), List.of());
    var r = new RowRepository(jdbc, new MetaModel("x", List.of(t), List.of(), "JOURNAL_EDITION"));
    assertThat(r.page("JOURNAL_EDITION", 0, 20).items()).isEmpty();
  }

  private static void insertPerson(long id, String nom, String prenom) {
    jdbc.update("INSERT INTO \"PERSONNE\" (\"ID_PERSONNE\", \"NOM\", \"PRENOM\") VALUES (?, ?, ?)", id, nom, prenom);
  }

  private static void deletePersons(long... ids) {
    for (long id : ids) {
      jdbc.update("DELETE FROM \"PERSONNE\" WHERE \"ID_PERSONNE\" = ?", id);
    }
  }

  private static List<Object> ids(Page<Map<String, Object>> p) {
    return p.items().stream().map(r -> r.get("ID_PERSONNE")).toList();
  }

  @Test
  void searchMultiTermsMatchesAcrossColumns() {
    insertPerson(800001, "DUPONT", "Jean");
    try {
      var p = repo.search("PERSONNE", List.of("dupont", "jean"), 0, 20);
      assertThat(ids(p)).contains(800001L);
      assertThat(p.items()).allSatisfy(r -> {
        String nomPrenom = (r.get("NOM") + " " + r.get("PRENOM")).toLowerCase();
        assertThat(nomPrenom).contains("dupont").contains("jean");
      });
    } finally {
      deletePersons(800001);
    }
  }

  @Test
  void searchIgnoresCaseAndAccents() {
    insertPerson(800002, "MARTIN", "Héloïse");
    insertPerson(800005, "DURAND", "Eloisette");
    try {
      assertThat(ids(repo.search("PERSONNE", List.of("Éloïset"), 0, 20))).containsExactly(800005L);
      assertThat(fr.portailgen.core.search.SearchNormalizer.normalize("Héloïse")).isEqualTo("heloise");
      assertThat(ids(repo.search("PERSONNE", List.of("HELOISE"), 0, 20))).containsExactly(800002L);
      assertThat(ids(repo.search("PERSONNE", List.of("héloïse"), 0, 20))).containsExactly(800002L);
      assertThat(ids(repo.search("PERSONNE", List.of("HÉLOÏSE"), 0, 20))).containsExactly(800002L);
      assertThat(ids(repo.search("PERSONNE", List.of("martin", "heloise"), 0, 20))).containsExactly(800002L);
    } finally {
      deletePersons(800002, 800005);
    }
  }

  @Test
  void searchEscapesLikeWildcards() {
    insertPerson(800003, "100%_TEST", "Zed");
    insertPerson(800004, "1000ATEST", "Zed");
    try {
      assertThat(ids(repo.search("PERSONNE", List.of("100%_"), 0, 20))).containsExactly(800003L);
      assertThat(ids(repo.search("PERSONNE", List.of("%"), 0, 20))).containsExactly(800003L);
      assertThat(ids(repo.search("PERSONNE", List.of("_"), 0, 20))).containsExactly(800003L);
      assertThat(repo.search("PERSONNE", List.of("o'brien\\\"; DROP"), 0, 20).items()).isEmpty();
    } finally {
      deletePersons(800003, 800004);
    }
  }

  @Test
  void searchRanksExactThenPrefixThenContains() {
    insertPerson(800010, "ZZCONTIENT-ALPHA", "x");
    insertPerson(800011, "ALPHAPREFIXE", "x");
    insertPerson(800012, "ALPHA", "x");
    try {
      assertThat(ids(repo.search("PERSONNE", List.of("alpha"), 0, 20))).containsExactly(800012L, 800011L, 800010L);
    } finally {
      deletePersons(800010, 800011, 800012);
    }
  }

  @Test
  void searchOnNumericColumnIsExactEquality() {
    assertThat(ids(repo.search("PERSONNE", List.of("12"), 0, 20))).containsExactly(12L);
  }

  @Test
  void searchWithoutSearchColumnsIsEmptyAndUnknownTableThrows() {
    assertThat(repo.search("JOURNAL_EDITION", List.of("abc"), 0, 20).items()).isEmpty();
    assertThatThrownBy(() -> repo.search("nope", List.of("abc"), 0, 20)).isInstanceOf(UnknownObjectException.class);
  }

  @Test
  void countAllCountsRows() {
    assertThat(repo.countAll("PERSONNE"))
        .isEqualTo(jdbc.queryForObject("SELECT count(*) FROM \"PERSONNE\"", Long.class));
  }

  @Test
  void searchQueryTimeoutAbortsBlockedQuery() throws Exception {
    var timed = new RowRepository(jdbc, model, null, java.time.Duration.ofMillis(500));
    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl(PG.getJdbcUrl());
    ds.setUser(PG.getUsername());
    ds.setPassword(PG.getPassword());
    try (var lockConn = ds.getConnection()) {
      lockConn.setAutoCommit(false);
      lockConn.createStatement().execute("LOCK TABLE \"PERSONNE\" IN ACCESS EXCLUSIVE MODE");
      long t0 = System.nanoTime();
      assertThatThrownBy(() -> timed.search("PERSONNE", List.of("dupont"), 0, 5))
          .isInstanceOf(org.springframework.dao.DataAccessException.class);
      assertThat(java.time.Duration.ofNanos(System.nanoTime() - t0)).isLessThan(java.time.Duration.ofSeconds(10));
      lockConn.rollback();
    }
    assertThat(timed.search("PERSONNE", List.of("dupont"), 0, 5)).isNotNull();
  }
}
