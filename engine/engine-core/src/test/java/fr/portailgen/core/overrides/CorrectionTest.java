package fr.portailgen.core.overrides;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.overrides.Correction.*;
import fr.portailgen.core.overrides.Overrides.ColumnOverride;
import fr.portailgen.core.overrides.Overrides.TableOverride;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CorrectionTest {

  private static Overrides empty() {
    return Overrides.empty();
  }

  private static ColumnOverride col(Overrides o, String t, String c) {
    TableOverride to = o.tables().get(t);
    return to == null ? null : to.columns().get(c);
  }

  @Test
  void tableLabel() {
    Overrides o = new TableLabel("PERSONNE", "Personne").applyTo(empty());
    assertThat(o.tables().get("PERSONNE").label()).isEqualTo("Personne");
    Overrides cleared = new TableLabel("PERSONNE", "  ").applyTo(o);
    assertThat(cleared.tables()).doesNotContainKey("PERSONNE");
  }

  @Test
  void tableLabelConserveLesAutresReglages() {
    Overrides o = new Overrides(null, Map.of("T", new TableOverride("A", null, null, null, List.of(), null)), null,
        null, null);
    Overrides r = new TableLabel("T", " ").applyTo(o);
    assertThat(r.tables().get("T").label()).isNull();
    assertThat(r.tables().get("T").searchColumns()).isEmpty();
  }

  @Test
  void columnLabelEtSuppression() {
    Overrides o = new ColumnLabel("T", "C", "Colonne").applyTo(empty());
    assertThat(col(o, "T", "C").label()).isEqualTo("Colonne");
    Overrides r = new ColumnLabel("T", "C", "  ").applyTo(o);
    assertThat(col(r, "T", "C")).isNull();
    assertThat(r.tables()).doesNotContainKey("T");
  }

  @Test
  void fakeConserve() {
    Overrides o = new Overrides(null, Map.of("PERSONNE", new TableOverride(null, null,
        Map.of("PER_VNOM", new ColumnOverride(null, null, "nom", null)), null, null, null)), null, null, null);
    Overrides r = new ColumnLabel("PERSONNE", "PER_VNOM", "Nom").applyTo(o);
    assertThat(col(r, "PERSONNE", "PER_VNOM").fake()).isEqualTo("nom");
    assertThat(col(r, "PERSONNE", "PER_VNOM").label()).isEqualTo("Nom");
    Overrides back = new ColumnLabel("PERSONNE", "PER_VNOM", null).applyTo(r);
    assertThat(col(back, "PERSONNE", "PER_VNOM").fake()).isEqualTo("nom");
  }

  @Test
  void columnHidden() {
    Overrides o = new ColumnHidden("T", "C", true).applyTo(empty());
    assertThat(col(o, "T", "C").hidden()).isTrue();
    Overrides r = new ColumnHidden("T", "C", false).applyTo(o);
    assertThat(col(r, "T", "C")).isNull();
  }

  @Test
  void columnCodes() {
    Map<String, String> codes = new LinkedHashMap<>();
    codes.put("1", "Oui");
    codes.put("0", "Non");
    Overrides o = new ColumnCodes("T", "C", codes).applyTo(empty());
    assertThat(col(o, "T", "C").codes().keySet()).containsExactly("1", "0");
    Overrides r = new ColumnCodes("T", "C", Map.of()).applyTo(o);
    assertThat(col(r, "T", "C")).isNull();
  }

  @Test
  void openColumns() {
    Overrides o = new OpenColumns("T", List.of("A", "B")).applyTo(empty());
    assertThat(o.tables().get("T").displayColumns()).containsExactly("A", "B");
    Overrides r = new OpenColumns("T", List.of()).applyTo(o);
    assertThat(r.tables()).doesNotContainKey("T");
  }

  @Test
  void entryPoint() {
    Overrides o = new EntryPoint("A", true, null).applyTo(empty());
    o = new EntryPoint("B", true, null).applyTo(o);
    assertThat(o.entryPoints()).containsExactly("A", "B");
    o = new EntryPoint("C", true, 0).applyTo(o);
    assertThat(o.entryPoints()).containsExactly("C", "A", "B");
    o = new EntryPoint("B", true, 0).applyTo(o);
    assertThat(o.entryPoints()).containsExactly("B", "C", "A");
    o = new EntryPoint("C", false, null).applyTo(o);
    assertThat(o.entryPoints()).containsExactly("B", "A");
  }

  @Test
  void appliquerNeModifiePasLOriginal() {
    Overrides o = empty();
    new TableLabel("T", "X").applyTo(o);
    assertThat(o.tables()).isEmpty();
  }

  @Test
  void jsonAvecDiscriminantType() {
    JsonMapper m = JsonMapper.builder().build();
    Correction c = m.readValue("{\"type\":\"columnLabel\",\"table\":\"T\",\"column\":\"C\",\"label\":\"L\"}",
        Correction.class);
    assertThat(c).isEqualTo(new ColumnLabel("T", "C", "L"));
    assertThat(m.writeValueAsString(new EntryPoint("T", true, 1))).contains("\"type\":\"entryPoint\"");
    for (String t : List.of("entryPoint", "tableLabel", "columnHidden", "columnCodes", "openColumns")) {
      assertThat(m.readValue("{\"type\":\"" + t + "\",\"table\":\"T\",\"active\":true,\"hidden\":true}", Correction.class))
          .isNotNull();
    }
  }
}
