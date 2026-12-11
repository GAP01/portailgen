package fr.portailgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaModelJson;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnalyseCommandTest {

  private static final String DDL = "../../clients/demo/ddl/historique_assurance_vie.sql";
  private static final String OVERRIDES = "../../clients/demo/overrides.json";

  private record Result(int code, String out, String err) {
  }

  private static Result run(String... args) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int code = PortailCli.execute(args, new PrintStream(out, true, StandardCharsets.UTF_8),
        new PrintStream(err, true, StandardCharsets.UTF_8));
    return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
  }

  @Test
  void analysesDemoDdl(@TempDir Path dir) {
    Path outFile = dir.resolve("metamodel.json");
    Result r = run("analyse", "--ddl", DDL, "--overrides", OVERRIDES, "--out", outFile.toString());
    assertThat(r.code()).isZero();
    MetaModel m = MetaModelJson.read(outFile);
    assertThat(m.tables()).hasSize(6);
    assertThat(m.centralTable()).isEqualTo("PERSONNE");
    MetaLink l = m.links().stream().filter(x -> x.id().equals("VERSEMENT(NUM_CTR)->CONTRAT"))
        .findFirst().orElseThrow();
    assertThat(l.kind()).isEqualTo(LinkKind.COMPOSITION);
    assertThat(r.out() + r.err()).contains("JOURNAL_EDITION");
  }

  @Test
  void missingDdlIsInputError(@TempDir Path dir) {
    Result r = run("analyse", "--ddl", dir.resolve("absent.sql").toString(), "--out",
        dir.resolve("m.json").toString());
    assertThat(r.code()).isEqualTo(2);
    assertThat(r.err()).contains("absent.sql");
  }

  @Test
  void invalidOverridesIsInputError(@TempDir Path dir) throws Exception {
    Path bad = dir.resolve("overrides.json");
    Files.writeString(bad, "{\"links\": {\"A(B)->C\": {\"kind\": \"BIZARRE\"}}}");
    Result r = run("analyse", "--ddl", DDL, "--overrides", bad.toString(), "--out",
        dir.resolve("m.json").toString());
    assertThat(r.code()).isEqualTo(2);
    assertThat(r.err()).contains("overrides.json").doesNotContain("\tat ");
  }

  @Test
  void unknownOverridesKeyIsInputError(@TempDir Path dir) throws Exception {
    Path bad = dir.resolve("overrides.json");
    Files.writeString(bad, "{\"centralTabel\": \"PERSONNE\"}");
    Result r = run("analyse", "--ddl", DDL, "--overrides", bad.toString(), "--out",
        dir.resolve("m.json").toString());
    assertThat(r.code()).isEqualTo(2);
    assertThat(r.err()).contains("overrides.json").contains("invalide");
  }

  @Test
  void unwritableOutIsInputError(@TempDir Path dir) {
    Result r = run("analyse", "--ddl", DDL, "--out", dir.resolve("absent/sub/m.json").toString());
    assertThat(r.code()).isEqualTo(2);
    assertThat(r.err()).contains("m.json");
  }

  private static final String MCD = "src/test/resources/mcd/mini-natstar.json";

  @Test
  void analyseMcd(@TempDir Path dir) {
    Path outFile = dir.resolve("metamodel.json");
    Result r = run("analyse", "--mcd", MCD, "--out", outFile.toString());
    assertThat(r.code()).isZero();
    assertThat(MetaModelJson.read(outFile).source()).isEqualTo("mcd:mini-natstar.json");
    assertThat(r.out()).contains("Métamodèle écrit");
  }

  @Test
  void mcdEtDdlExclusifs(@TempDir Path dir) {
    Result r = run("analyse", "--mcd", MCD, "--ddl", DDL, "--out", dir.resolve("m.json").toString());
    assertThat(r.code()).isNotZero();
  }

  @Test
  void mcdIntrouvable(@TempDir Path dir) {
    Result r = run("analyse", "--mcd", dir.resolve("absent.json").toString(), "--out",
        dir.resolve("m.json").toString());
    assertThat(r.code()).isNotZero();
    assertThat(r.err()).contains("MCD introuvable");
  }

  @Test
  void badJdbcIsInputError(@TempDir Path dir) throws Exception {
    Path mm = dir.resolve("m.json");
    Result a = run("analyse", "--ddl", DDL, "--overrides", OVERRIDES, "--out", mm.toString());
    assertThat(a.code()).isZero();
    Result r = run("seed", "--metamodel", mm.toString(), "--jdbc-url",
        "jdbc:postgresql://localhost:1/x", "--user", "u", "--password", "p");
    assertThat(r.code()).isEqualTo(2);
  }
}
