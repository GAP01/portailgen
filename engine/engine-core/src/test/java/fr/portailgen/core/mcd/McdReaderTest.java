package fr.portailgen.core.mcd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.portailgen.core.detect.AnalysisReport;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.raw.RawColumn;
import fr.portailgen.core.raw.RawForeignKey;
import fr.portailgen.core.raw.RawSchema;
import fr.portailgen.core.raw.RawTable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class McdReaderTest {

  private static Path fixture;
  private static RawSchema schema;

  @BeforeAll
  static void load() throws Exception {
    fixture = Paths.get(McdReaderTest.class.getResource("/mcd/mini-natstar.json").toURI());
    schema = McdReader.read(fixture);
  }

  private static RawTable table(String name) {
    return schema.tables().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
  }

  private static RawColumn col(String table, String name) {
    return table(table).columns().stream().filter(c -> c.name().equals(name)).findFirst().orElseThrow();
  }

  private static RawForeignKey fk(String name) {
    return schema.foreignKeys().stream().filter(f -> f.constraintName().equals(name)).findFirst().orElseThrow();
  }

  @Test
  void tablesSontLesClasses() {
    assertThat(schema.tables()).extracting(RawTable::name)
        .containsExactly("ZZCLIENT", "ZZPHYS", "ZZCONTRAT", "ZZPROD");
    assertThat(table("ZZCLIENT").comment()).isEqualTo("Client (Classe historisée)");
  }

  @Test
  void memoryEtSetofNeSontPasDesColonnes() {
    assertThat(table("ZZCLIENT").columns()).extracting(RawColumn::name)
        .doesNotContain("CLI_VCALCUL", "CLIMS_CTR_LST");
  }

  @Test
  void libelleTextPuisDescr() {
    assertThat(col("ZZCLIENT", "CLI_VNOM").comment()).isEqualTo("Nom");
    assertThat(col("ZZCLIENT", "CLI_DDATNAI").comment()).isEqualTo("Date de naissance du client");
  }

  @Test
  void typesParConvention() {
    RawColumn montant = col("ZZCLIENT", "CLI_FMONTOT");
    assertThat(montant.nativeType()).isEqualTo("NUMBER");
    assertThat(montant.precision()).isEqualTo(18);
    assertThat(montant.scale()).isEqualTo(2);
    assertThat(col("ZZCLIENT", "CLI_EINDACT").scale()).isEqualTo(0);
    assertThat(col("ZZCLIENT", "CLI_DDATNAI").nativeType()).isEqualTo("DATE");
    assertThat(col("ZZCLIENT", "CLI_TCURIEUX").nativeType()).isEqualTo("VARCHAR2");
    assertThat(schema.warnings()).filteredOn(w -> w.contains("ZZCLIENT.CLI_TCURIEUX")).hasSize(1);
  }

  @Test
  void cleSansPrimaryDeduiteDuIide() {
    assertThat(table("ZZCONTRAT").primaryKey()).containsExactly("CTR_IIDE");
    assertThat(schema.warnings()).anyMatch(w -> w.contains("ZZCONTRAT") && w.contains("CTR_IIDE"));
  }

  @Test
  void heritage() {
    RawTable phys = table("ZZPHYS");
    assertThat(phys.primaryKey()).containsExactly("CLI_IIDE");
    assertThat(phys.columns()).extracting(RawColumn::name).containsExactly("CLI_IIDE", "PHS_VPROF");
    RawColumn pk = col("ZZPHYS", "CLI_IIDE");
    assertThat(pk.nullable()).isFalse();
    assertThat(pk.nativeType()).isEqualTo(col("ZZCLIENT", "CLI_IIDE").nativeType());
    assertThat(pk.precision()).isEqualTo(col("ZZCLIENT", "CLI_IIDE").precision());
    RawForeignKey f = fk("FK_ZZPHYS_CLI_IIDE");
    assertThat(f.fromTable()).isEqualTo("ZZPHYS");
    assertThat(f.fromColumns()).containsExactly("CLI_IIDE");
    assertThat(f.toTable()).isEqualTo("ZZCLIENT");
    assertThat(schema.warnings()).anyMatch(w -> w.contains("PHS_IIDE") && w.contains("ignorée"));
  }

  @Test
  void refto() {
    RawForeignKey titu = fk("FK_ZZCONTRAT_CTR_R_CLI_TITU");
    assertThat(titu.toTable()).isEqualTo("ZZCLIENT");
    assertThat(col("ZZCONTRAT", "CTR_R_PRD_PROD").nativeType()).isEqualTo("VARCHAR2");
    assertThat(fk("FK_ZZCONTRAT_CTR_R_CTR_ORIG").toTable()).isEqualTo("ZZCONTRAT");
    assertThat(col("ZZCONTRAT", "CTR_R_CTR_ORIG").nullable()).isTrue();
    assertThat(col("ZZCONTRAT", "CTR_R_CLI_TITU").nullable()).isFalse();
    assertThat(col("ZZCONTRAT", "CTR_R_PRD_PROD").nullable()).isFalse();
    assertThat(col("ZZCLIENT", "CLI_VNOM").nullable()).isTrue();
    assertThat(col("ZZCONTRAT", "CTRRCNUMSOC").nullable()).isTrue();
    assertThat(col("ZZCLIENT", "CLI_IIDE").nullable()).isFalse();
  }

  @Test
  void cibleAbsente() {
    RawColumn c = col("ZZCLIENT", "CLI_R_PAY_RESID");
    assertThat(c.nativeType()).isEqualTo("NUMBER");
    assertThat(c.precision()).isEqualTo(18);
    assertThat(c.scale()).isEqualTo(0);
    assertThat(schema.foreignKeys()).noneMatch(f -> f.fromColumns().contains("CLI_R_PAY_RESID"));
    assertThat(schema.warnings()).filteredOn(w -> w.contains("ZZPAYS")).hasSize(1)
        .allMatch(w -> w.contains("ZZCLIENT.CLI_R_PAY_RESID"));
  }

  @Test
  void detectionDeBoutEnBout() {
    AnalysisReport report = new Detector().detect(schema, "mcd:mini");
    List<MetaLink> links = report.model().links();
    assertThat(links).anySatisfy(l -> {
      assertThat(l.id()).isEqualTo("ZZCONTRAT(CTR_R_CLI_TITU)->ZZCLIENT");
      assertThat(l.kind()).isEqualTo(LinkKind.REFERENCE);
    });
    assertThat(links).anySatisfy(l -> {
      assertThat(l.id()).isEqualTo("ZZPHYS(CLI_IIDE)->ZZCLIENT");
      assertThat(l.kind()).isEqualTo(LinkKind.COMPOSITION);
    });
    MetaTable client = report.model().tables().stream().filter(t -> t.name().equals("ZZCLIENT")).findFirst().orElseThrow();
    MetaColumn nom = client.columns().stream().filter(c -> c.name().equals("CLI_VNOM")).findFirst().orElseThrow();
    assertThat(nom.label()).isEqualTo("Nom");
    assertThat(client.label()).isEqualTo("Client");
  }

  @Test
  void jsonInvalide(@TempDir Path dir) throws IOException {
    Path f = dir.resolve("casse.json");
    Files.writeString(f, "{ \"A\": ");
    assertThatThrownBy(() -> McdReader.read(f)).isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("casse.json");
  }

  @Test
  void racineTableau(@TempDir Path dir) throws IOException {
    Path f = dir.resolve("tableau.json");
    Files.writeString(f, "[]");
    assertThatThrownBy(() -> McdReader.read(f)).isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tableau.json");
  }
}
