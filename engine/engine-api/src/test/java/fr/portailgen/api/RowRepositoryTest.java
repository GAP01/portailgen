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
  void personnePagination() {
    var p = repo.page("PERSONNE", 1, 20);
    assertThat(p.total()).isEqualTo(50);
    assertThat(p.items()).hasSize(20);
    assertThat(repo.page("PERSONNE", 2, 20).items()).hasSize(10);
  }
}
