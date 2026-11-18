package fr.portailgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class PostgresCommandsTest {

  private static final String DDL = "../../clients/demo/ddl/historique_assurance_vie.sql";

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  private record Result(int code, String out, String err) {
  }

  private static Result run(String... args) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int code = PortailCli.execute(args, new PrintStream(out, true, StandardCharsets.UTF_8),
        new PrintStream(err, true, StandardCharsets.UTF_8));
    return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
  }

  private static void exec(String sql) throws Exception {
    try (Connection c = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        Statement s = c.createStatement()) {
      s.execute(sql);
    }
  }

  private static long count(String sql) throws Exception {
    try (Connection c = DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
      rs.next();
      return rs.getLong(1);
    }
  }

  private static Result seed(Path mm, String... extra) {
    String[] base = {"seed", "--metamodel", mm.toString(), "--jdbc-url", PG.getJdbcUrl(), "--user",
        PG.getUsername(), "--password", PG.getPassword(), "--rows", "5"};
    String[] all = new String[base.length + extra.length];
    System.arraycopy(base, 0, all, 0, base.length);
    System.arraycopy(extra, 0, all, base.length, extra.length);
    return run(all);
  }

  @Test
  void seedRefusesForeignTablesUnlessForced(@TempDir Path dir) throws Exception {
    Path mm = dir.resolve("m.json");
    assertThat(run("analyse", "--ddl", DDL, "--out", mm.toString()).code()).isZero();
    exec("DROP TABLE IF EXISTS \"PERSONNE\" CASCADE");
    exec("DROP TABLE IF EXISTS portailgen_demo");
    exec("CREATE TABLE \"PERSONNE\" (\"ID_PERSONNE\" bigint PRIMARY KEY)");
    exec("INSERT INTO \"PERSONNE\" VALUES (1)");
    Result r = seed(mm);
    assertThat(r.code()).isEqualTo(2);
    assertThat(r.err()).contains("PERSONNE").contains("--force");
    assertThat(count("SELECT count(*) FROM \"PERSONNE\"")).isEqualTo(1);
    Result forced = seed(mm, "--force");
    assertThat(forced.code()).isZero();
    assertThat(count("SELECT count(*) FROM \"PERSONNE\"")).isEqualTo(5);
    // ré-exécution sans --force : la base est désormais marquée
    assertThat(seed(mm).code()).isZero();
  }

  @Test
  void analyseUnknownSchemaIsInputError(@TempDir Path dir) {
    Result r = run("analyse", "--jdbc-url", PG.getJdbcUrl(), "--user", PG.getUsername(), "--password",
        PG.getPassword(), "--schema", "PUBLIC", "--out", dir.resolve("m.json").toString());
    assertThat(r.code()).isEqualTo(2);
    assertThat(r.err()).contains("Aucune table trouvée dans le schéma PUBLIC").contains("casse");
  }
}
