package fr.portailgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IndexScriptCommandTest {

  private static final String DDL = "../../clients/demo/ddl/historique_assurance_vie.sql";

  private static int run(ByteArrayOutputStream err, String... args) {
    return PortailCli.execute(args, new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
        new PrintStream(err, true, StandardCharsets.UTF_8));
  }

  @Test
  void writesScript(@TempDir Path dir) throws Exception {
    Path mm = dir.resolve("m.json");
    assertThat(run(new ByteArrayOutputStream(), "analyse", "--ddl", DDL, "--out", mm.toString())).isZero();
    Path sql = dir.resolve("index.sql");
    assertThat(run(new ByteArrayOutputStream(), "index-script", "--metamodel", mm.toString(), "--out",
        sql.toString())).isZero();
    assertThat(Files.readString(sql, StandardCharsets.UTF_8)).startsWith("-- Script à remettre au DBA")
        .contains("pg_trgm");
  }

  @Test
  void missingMetamodelIsInputError(@TempDir Path dir) {
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int code = run(err, "index-script", "--metamodel", dir.resolve("absent.json").toString(), "--out",
        dir.resolve("i.sql").toString());
    assertThat(code).isEqualTo(2);
    assertThat(err.toString(StandardCharsets.UTF_8)).contains("absent.json");
  }
}
