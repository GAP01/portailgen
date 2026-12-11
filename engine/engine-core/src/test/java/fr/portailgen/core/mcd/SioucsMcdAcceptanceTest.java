package fr.portailgen.core.mcd;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.SqlType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Acceptation sur le MCD réel de SIOUCS (document client confidentiel, lu à l'exécution seulement). */
class SioucsMcdAcceptanceTest {

  private static Path mcd;
  private static MetaModel model;

  @BeforeAll
  static void load() {
    Path dir = Path.of("").toAbsolutePath();
    while (dir != null && !Files.exists(dir.resolve("mvnw"))) {
      dir = dir.getParent();
    }
    Path p = dir == null ? null : dir.resolve("Doc de travail").resolve("MCD_SIOUCS_mini.json");
    Assumptions.assumeTrue(p != null && Files.exists(p), "MCD réel absent : test ignoré");
    mcd = p;
    model = new Detector().detect(McdReader.read(mcd), "mcd:" + mcd.getFileName()).model();
  }

  private static final Map<String, Integer> COLUMNS = Map.ofEntries(
      Map.entry("CEDEM", 27), Map.entry("CEEMI", 118), Map.entry("CEMVTTST", 85),
      Map.entry("CEOPE", 15), Map.entry("CESTI", 142), Map.entry("CETRACON", 26),
      Map.entry("CLTRANS", 29), Map.entry("CLADRROL", 9), Map.entry("PEPERSON", 72),
      Map.entry("PEPHYSIQ", 67), Map.entry("PEPERROL", 9), Map.entry("PEADRESS", 28),
      Map.entry("PEDMCBAN", 29), Map.entry("PEMANDAT", 20));

  @Test
  void tablesAndColumnCounts() {
    assertThat(model.tables()).hasSize(14);
    assertThat(model.tables().stream().mapToInt(t -> t.columns().size()).sum()).isEqualTo(676);
    COLUMNS.forEach((name, n) ->
        assertThat(model.table(name).orElseThrow().columns()).as(name).hasSize(n));
  }

  @Test
  void primaryKeys() {
    assertThat(model.table("CEEMI").orElseThrow().primaryKey()).containsExactly("EMI_IIDE");
    assertThat(model.table("PEPHYSIQ").orElseThrow().primaryKey()).containsExactly("PER_IIDE");
  }

  @Test
  void links() {
    Set<String> ids = new HashSet<>();
    model.links().forEach(l -> ids.add(l.id()));
    assertThat(ids).contains(
        "CLADRROL(ADO_R_PER_PROP)->PEPERSON", "CLADRROL(ADO_R_STI)->CESTI",
        "CLADRROL(ADO_R_ADR)->PEADRESS", "CLADRROL(ADO_R_PRL)->PEPERROL",
        "CEEMI(EMI_R_STI_LIESTI)->CESTI", "CEMVTTST(MST_R_EMI_GENMVT)->CEEMI",
        "PEPHYSIQ(PER_IIDE)->PEPERSON", "CLTRANS(TRA_R_TRC_TRACON)->CETRACON");
  }

  @Test
  void referenceColumnTypeFollowsTarget() {
    var col = model.table("CLTRANS").orElseThrow().columns().stream()
        .filter(c -> c.name().equals("TRA_R_TRC_TRACON")).findFirst().orElseThrow();
    assertThat(col.type()).isEqualTo(SqlType.STRING);
  }

  @Test
  void memoryAndSetofAttributesAreNotColumns() throws Exception {
    JsonNode root = JsonMapper.builder().build().readTree(Files.readAllBytes(mcd));
    for (MetaTable t : model.tables()) {
      JsonNode cls = root.get(t.name());
      Set<String> columns = new HashSet<>();
      t.columns().forEach(c -> columns.add(c.name()));
      for (var a : cls.properties()) {
        JsonNode v = a.getValue();
        if (!v.isObject()) {
          continue;
        }
        boolean memory = v.has("memory") && "YES".equalsIgnoreCase(v.get("memory").asString());
        boolean setof = v.has("kind") && "SETOF".equals(v.get("kind").asString());
        if (memory || setof) {
          assertThat(columns).as(t.name()).doesNotContain(a.getKey());
        }
      }
    }
  }
}
