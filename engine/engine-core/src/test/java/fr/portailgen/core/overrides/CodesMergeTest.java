package fr.portailgen.core.overrides;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.detect.AnalysisReport;
import fr.portailgen.core.model.*;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CodesMergeTest {

  private static MetaColumn col(String n, SqlType type) {
    return new MetaColumn(n, n, type, "X", 10, null, null, true, false);
  }

  private static AnalysisReport detected() {
    MetaTable t = new MetaTable("T", "T", List.of(col("FAM", SqlType.STRING), col("FLAG", SqlType.INTEGER)),
        List.of("FAM"), List.of("FAM"));
    return new AnalysisReport(new MetaModel("src", List.of(t), List.of(), null), List.of());
  }

  private static Map<String, String> flag() {
    Map<String, String> m = new LinkedHashMap<>();
    m.put("0", "Non");
    m.put("1", "Oui");
    return m;
  }

  private static AnalysisReport merge(String column, Overrides.ColumnOverride co) {
    Overrides.TableOverride to = new Overrides.TableOverride(null, null, Map.of(column, co), null, null, null);
    return new OverridesMerger().merge(detected(), new Overrides(null, Map.of("T", to), null, null, null));
  }

  private static MetaColumn column(AnalysisReport r, String name) {
    return r.model().table("T").orElseThrow().columns().stream().filter(c -> c.name().equals(name))
        .findFirst().orElseThrow();
  }

  @Test
  void codesAppliques() {
    Map<String, String> codes = Map.of("FV1", "Famille vie individuelle");
    MetaColumn c = column(merge("FAM", new Overrides.ColumnOverride(null, null, null, null, codes)), "FAM");
    assertThat(c.codes()).isEqualTo(codes);
    assertThat(c.codeLabel("FV1")).isEqualTo("Famille vie individuelle");
    assertThat(c.codeLabel("FV9")).isNull();
    assertThat(c.codeLabel(null)).isNull();
  }

  @Test
  void codeNumerique() {
    MetaColumn c = column(merge("FLAG", new Overrides.ColumnOverride(null, null, null, null, flag())), "FLAG");
    assertThat(c.codeLabel(1)).isEqualTo("Oui");
    assertThat(c.codeLabel(1L)).isEqualTo("Oui");
  }

  @Test
  void codesAlimententLeSeed() {
    AnalysisReport r = merge("FLAG", new Overrides.ColumnOverride(null, null, null, null, flag()));
    assertThat(r.model().seedHints().tables().get("T").columns().get("FLAG"))
        .isEqualTo(new MetaSeedHints.ColumnFake("code", List.of("0", "1")));
    assertThat(r.warnings()).isEmpty();

    AnalysisReport r2 = merge("FLAG",
        new Overrides.ColumnOverride(null, null, null, List.of("7", "8"), flag()));
    assertThat(r2.model().seedHints().tables().get("T").columns().get("FLAG"))
        .isEqualTo(new MetaSeedHints.ColumnFake("code", List.of("7", "8")));
  }

  @Test
  void colonneInconnueAvertit() {
    AnalysisReport r = merge("FANTOME", new Overrides.ColumnOverride(null, null, null, null, flag()));
    assertThat(r.warnings()).hasSize(1).allMatch(w -> w.contains("FANTOME"));
    assertThat(column(r, "FAM").codes()).isEmpty();
    assertThat(column(r, "FLAG").codes()).isEmpty();
  }

  @Test
  void jsonAllerRetour(@TempDir Path dir) {
    MetaModel m = merge("FLAG", new Overrides.ColumnOverride(null, null, null, null, flag())).model();
    Path f = dir.resolve("m.json");
    MetaModelJson.write(m, f);
    MetaColumn c = MetaModelJson.read(f).table("T").orElseThrow().columns().get(1);
    assertThat(c.codes()).isEqualTo(flag());
    assertThat(List.copyOf(c.codes().keySet())).containsExactly("0", "1");
    assertThat(MetaModelJson.read(f).table("T").orElseThrow().columns().get(0).codes()).isEmpty();
  }
}
