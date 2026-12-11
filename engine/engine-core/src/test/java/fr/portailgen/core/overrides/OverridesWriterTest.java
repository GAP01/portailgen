package fr.portailgen.core.overrides;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OverridesWriterTest {

  @TempDir
  Path tmp;

  private void roundTrip(String source) throws Exception {
    Path src = Path.of("../..").resolve(source).normalize();
    Overrides before = Overrides.read(src);
    Path out = tmp.resolve("o.json");
    OverridesWriter.write(before, out);
    assertThat(Overrides.read(out)).isEqualTo(before);
  }

  @Test
  void allerRetourSansPerte() throws Exception {
    roundTrip("clients/demo/overrides.json");
    roundTrip("clients/sioucs/overrides.json");
  }

  @Test
  void searchColumnsVideSurvit() {
    Overrides.TableOverride t = new Overrides.TableOverride(null, null, null, null, List.of(), null);
    Overrides before = new Overrides("T", Map.of("T", t), null, null, null);
    Path out = tmp.resolve("o.json");
    OverridesWriter.write(before, out);
    Overrides after = Overrides.read(out);
    assertThat(after.tables().get("T").searchColumns()).isNotNull().isEmpty();
    assertThat(after).isEqualTo(before);
  }

  @Test
  void champsNullOmisEtPasDeFichierTemporaire() throws Exception {
    Overrides o = new Overrides("T", Map.of("T", new Overrides.TableOverride("Lib", null, null, null, null, null)),
        null, null, null);
    Path out = tmp.resolve("o.json");
    OverridesWriter.write(o, out);
    String json = Files.readString(out);
    assertThat(json).doesNotContain("null").contains("\n  \"centralTable\"");
    assertThat(tmp.resolve("o.json.tmp")).doesNotExist();
  }

  @Test
  void finsDeLigneLfEtPasDEspaceAvantLesDeuxPoints() throws Exception {
    Overrides o = new Overrides("T", Map.of("T", new Overrides.TableOverride("Lib", List.of("A", "B"), null, null,
        null, null)), null, null, null);
    Path out = tmp.resolve("o.json");
    OverridesWriter.write(o, out);
    String json = Files.readString(out);
    assertThat(json).doesNotContain("\r").doesNotContain("\" :").contains("\"centralTable\": \"T\"").endsWith("}\n");
  }

  @Test
  void echecDuDeplacementNeLaissePasDeTmp() throws Exception {
    Path target = tmp.resolve("cible");
    Files.createDirectories(target);
    Files.writeString(target.resolve("x"), "x");
    org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
        () -> OverridesWriter.write(Overrides.empty(), target));
    assertThat(tmp.resolve("cible.tmp")).doesNotExist();
  }

  @Test
  void sectionsRacineVidesOmises() throws Exception {
    Path out = tmp.resolve("o.json");
    OverridesWriter.write(Overrides.empty(), out);
    assertThat(Files.readString(out)).doesNotContain("tables").doesNotContain("links")
        .doesNotContain("shortcuts").doesNotContain("removedLinks");
    assertThat(Overrides.read(out)).isEqualTo(Overrides.empty());
  }
}
