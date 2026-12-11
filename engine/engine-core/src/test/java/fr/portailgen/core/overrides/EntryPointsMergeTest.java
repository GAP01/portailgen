package fr.portailgen.core.overrides;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.detect.AnalysisReport;
import fr.portailgen.core.model.*;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EntryPointsMergeTest {

  private static MetaColumn col(String n) {
    return new MetaColumn(n, n, SqlType.STRING, "VARCHAR2", 10, null, null, true, false);
  }

  private static AnalysisReport detected() {
    MetaTable personne = new MetaTable("PERSONNE", "Personne", List.of(col("ID")), List.of("ID"), List.of("ID"));
    MetaTable contrat = new MetaTable("CONTRAT", "Contrat", List.of(col("NUM")), List.of("NUM"), List.of("NUM"));
    MetaTable adresse = new MetaTable("ADRESSE", "Adresse", List.of(col("ID")), List.of("ID"), List.of("ID"));
    return new AnalysisReport(new MetaModel("src", List.of(personne, contrat, adresse), List.of(), null), List.of());
  }

  private static AnalysisReport merge(List<String> entryPoints) {
    return new OverridesMerger().merge(detected(),
        new Overrides(null, null, null, null, null, null, entryPoints));
  }

  @Test
  void absentGardeToutesLesTables() {
    MetaModel m = merge(null).model();
    assertThat(m.entryPoints()).isEmpty();
    assertThat(m.isEntryPoint("PERSONNE")).isTrue();
  }

  @Test
  void listeConserveOrdre() {
    MetaModel m = merge(List.of("CONTRAT", "PERSONNE")).model();
    assertThat(m.entryPoints()).isEqualTo(List.of("CONTRAT", "PERSONNE"));
    assertThat(m.isEntryPoint("ADRESSE")).isFalse();
    assertThat(m.isEntryPoint("CONTRAT")).isTrue();
  }

  @Test
  void tableInconnueIgnoreeAvecAvertissement() {
    AnalysisReport r = merge(List.of("PERSONNE", "FANTOME"));
    assertThat(r.model().entryPoints()).isEqualTo(List.of("PERSONNE"));
    assertThat(r.warnings()).hasSize(1).allMatch(w -> w.contains("FANTOME"));
  }

  @Test
  void listeVideTraiteeCommeAbsente() {
    AnalysisReport r = merge(List.of());
    assertThat(r.model().entryPoints()).isEmpty();
    assertThat(r.warnings()).hasSize(1).allMatch(w -> w.contains("entryPoints"));
  }

  @Test
  void jsonAllerRetour(@TempDir Path dir) {
    MetaModel m = merge(List.of("CONTRAT")).model();
    Path f = dir.resolve("m.json");
    MetaModelJson.write(m, f);
    assertThat(MetaModelJson.read(f).entryPoints()).isEqualTo(List.of("CONTRAT"));
  }
}
