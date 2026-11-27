package fr.portailgen.core.detect;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.model.*;
import fr.portailgen.core.raw.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DetectorTest {

  private static RawColumn col(String n, String t, boolean nullable, String comment) {
    return new RawColumn(n, t, null, null, null, nullable, comment);
  }

  private static RawColumn str(String n) {
    return col(n, "VARCHAR2", true, null);
  }

  private static RawColumn num(String n, boolean nullable) {
    return new RawColumn(n, "NUMBER", null, 10, 0, nullable, null);
  }

  private static RawTable table(String n, List<RawColumn> cols, String... pk) {
    return new RawTable(null, n, cols, List.of(pk), null);
  }

  private static RawSchema schema(List<RawTable> t, List<RawForeignKey> fk) {
    return new RawSchema(t, fk, new ArrayList<>(List.of("w0")));
  }

  private static RawTable personne() {
    return table("PERSONNE", List.of(num("ID_PERSONNE", false), str("NOM"), str("PRENOM"), str("EMAIL")),
        "ID_PERSONNE");
  }

  private static RawTable contrat() {
    return table("CONTRAT", List.of(num("NUM_CTR", false), str("ASSURE_R_PERSONNE"),
        col("DT_EFF_CTR", "DATE", true, " Date d'effet du contrat "), col("DT_TERME", "DATE", true, "  ")),
        "NUM_CTR");
  }

  private static AnalysisReport run(List<RawTable> t, List<RawForeignKey> fk) {
    return new Detector().detect(schema(t, fk), "demo");
  }

  @Test
  void conventionLinkTargetsPk() {
    var r = run(List.of(personne(), contrat()), List.of());
    assertThat(r.model().source()).isEqualTo("demo");
    assertThat(r.model().links()).hasSize(1);
    MetaLink l = r.model().links().get(0);
    assertThat(l.id()).isEqualTo("CONTRAT(ASSURE_R_PERSONNE)->PERSONNE");
    assertThat(l.toColumns()).containsExactly("ID_PERSONNE");
    assertThat(l.source()).isEqualTo(LinkSource.NAMING_CONVENTION);
    assertThat(l.kind()).isEqualTo(LinkKind.REFERENCE);
    assertThat(l.confidence()).isEqualTo(0.8);
    assertThat(r.warnings()).startsWith("w0");
  }

  @Test
  void conventionPicksExistingTable() {
    var t = table("T", List.of(num("ID", false), str("X_R_TYPE_R_PERSONNE")), "ID");
    var r = run(List.of(personne(), t), List.of());
    assertThat(r.model().links()).hasSize(1);
    assertThat(r.model().links().get(0).toTable()).isEqualTo("PERSONNE");
  }

  @Test
  void conventionWithCompositePkWarns() {
    var tgt = table("PERSONNE", List.of(num("A", false), num("B", false)), "A", "B");
    var t = table("T", List.of(num("ID", false), str("X_R_PERSONNE")), "ID");
    var r = run(List.of(tgt, t), List.of());
    assertThat(r.model().links()).isEmpty();
    assertThat(r.warnings()).anyMatch(w -> w.contains("X_R_PERSONNE") && w.contains("PERSONNE"));
  }

  @Test
  void declaredFkWinsOverConvention() {
    var ctr = table("CONTRAT", List.of(num("NUM_CTR", false)), "NUM_CTR");
    var t = table("AVENANT", List.of(num("ID", false), num("CTR_R_CONTRAT", true)), "ID");
    var fk = new RawForeignKey("FK1", "AVENANT", List.of("CTR_R_CONTRAT"), "CONTRAT", List.of(), false);
    var r = run(List.of(ctr, t), List.of(fk));
    assertThat(r.model().links()).hasSize(1);
    MetaLink l = r.model().links().get(0);
    assertThat(l.source()).isEqualTo(LinkSource.DECLARED_FK);
    assertThat(l.confidence()).isEqualTo(1.0);
    assertThat(l.toColumns()).containsExactly("NUM_CTR");
  }

  @Test
  void cascadeIsComposition() {
    var b = table("BENEFICIAIRE", List.of(num("ID", false), num("NUM_CTR", true)), "ID");
    var fk = new RawForeignKey("FK", "BENEFICIAIRE", List.of("NUM_CTR"), "CONTRAT", List.of("NUM_CTR"), true);
    var r = run(List.of(contrat(), b), List.of(fk));
    assertThat(r.model().linksFrom("BENEFICIAIRE").get(0).kind()).isEqualTo(LinkKind.COMPOSITION);
  }

  @Test
  void fkInsidePkIsComposition() {
    var b = table("LIGNE", List.of(num("NUM_CTR", false), num("N", false)), "NUM_CTR", "N");
    var fk = new RawForeignKey("FK", "LIGNE", List.of("NUM_CTR"), "CONTRAT", List.of("NUM_CTR"), false);
    var r = run(List.of(contrat(), b), List.of(fk));
    assertThat(r.model().linksFrom("LIGNE").get(0).kind()).isEqualTo(LinkKind.COMPOSITION);
  }

  @Test
  void plainFkIsReference() {
    var b = table("VERSEMENT", List.of(num("ID", false), num("NUM_CTR", false)), "ID");
    var fk = new RawForeignKey("FK", "VERSEMENT", List.of("NUM_CTR"), "CONTRAT", List.of("NUM_CTR"), false);
    var r = run(List.of(contrat(), b), List.of(fk));
    assertThat(r.model().linksFrom("VERSEMENT").get(0).kind()).isEqualTo(LinkKind.REFERENCE);
  }

  @Test
  void unknownFkTargetIsIgnoredWithWarning() {
    var b = table("VERSEMENT", List.of(num("ID", false), num("X", true)), "ID");
    var fk = new RawForeignKey("FK", "VERSEMENT", List.of("X"), "FANTOME", List.of(), false);
    var r = run(List.of(b), List.of(fk));
    assertThat(r.model().links()).isEmpty();
    assertThat(r.warnings()).anyMatch(w -> w.contains("FANTOME"));
  }

  @Test
  void centralIsMostReferenced() {
    var a = table("A", List.of(num("ID", false), num("P", true)), "ID");
    var b = table("B", List.of(num("ID", false), num("P", true), num("C", true)), "ID");
    var c = table("C", List.of(num("ID", false), num("P", true)), "ID");
    var fks = List.of(
        new RawForeignKey("1", "A", List.of("P"), "PERSONNE", List.of(), false),
        new RawForeignKey("2", "B", List.of("P"), "PERSONNE", List.of(), false),
        new RawForeignKey("3", "C", List.of("P"), "PERSONNE", List.of(), false),
        new RawForeignKey("4", "A", List.of("P"), "CONTRAT", List.of(), false),
        new RawForeignKey("5", "B", List.of("C"), "CONTRAT", List.of(), false),
        new RawForeignKey("6", "CONTRAT", List.of("NUM_CTR"), "CONTRAT", List.of(), false));
    var r = run(List.of(a, b, c, personne(), contrat()), fks);
    assertThat(r.model().centralTable()).isEqualTo("PERSONNE");
  }

  @Test
  void centralTieIsAlphabetical() {
    var a = table("A", List.of(num("ID", false), num("P", true), num("Q", true)), "ID");
    var fks = List.of(
        new RawForeignKey("1", "A", List.of("P"), "PERSONNE", List.of(), false),
        new RawForeignKey("2", "A", List.of("Q"), "CONTRAT", List.of(), false));
    var ctr = table("CONTRAT", List.of(num("NUM_CTR", false)), "NUM_CTR");
    var r = run(List.of(a, personne(), ctr), fks);
    assertThat(r.model().centralTable()).isEqualTo("CONTRAT");
  }

  @Test
  void labelsFromCommentOrHumanized() {
    var r = run(List.of(contrat()), List.of());
    var cols = r.model().table("CONTRAT").orElseThrow().columns();
    assertThat(cols.stream().filter(c -> c.name().equals("DT_EFF_CTR")).findFirst().orElseThrow().label())
        .isEqualTo("Date d'effet du contrat");
    assertThat(cols.stream().filter(c -> c.name().equals("DT_TERME")).findFirst().orElseThrow().label())
        .isEqualTo("Dt terme");
    assertThat(Humanizer.humanize("DT_EFF_CTR")).isEqualTo("Dt eff ctr");
    assertThat(r.model().table("CONTRAT").orElseThrow().label()).isEqualTo("Contrat");
  }

  @Test
  void typesAreMapped() {
    var t = table("T", List.of(
        col("A", "NVARCHAR2", true, null), col("B", "CLOB", true, null),
        new RawColumn("C", "NUMBER", null, null, 0, true, null),
        new RawColumn("D", "NUMBER", null, 10, 2, true, null),
        col("E", "NUMBER", true, null), col("F", "DATE", true, null),
        col("G", "TIMESTAMP(6) WITH TIME ZONE", true, null),
        col("H", "BOOLEAN", true, null), col("I", "VIRTUAL", true, null),
        col("J", "SMALLINT", true, null), col("K", "FLOAT", true, null),
        col("L", "DOUBLE PRECISION", true, null), col("M", "REAL", true, null),
        col("N", "BINARY_DOUBLE", true, null), col("O", "FLOAT8", true, null)));
    var cols = run(List.of(t), List.of()).model().tables().get(0).columns();
    assertThat(cols.stream().map(MetaColumn::type)).containsExactly(
        SqlType.STRING, SqlType.TEXT, SqlType.INTEGER, SqlType.DECIMAL, SqlType.DECIMAL,
        SqlType.DATE, SqlType.TIMESTAMP, SqlType.BOOLEAN, SqlType.OTHER, SqlType.INTEGER,
        SqlType.DECIMAL, SqlType.DECIMAL, SqlType.DECIMAL, SqlType.DECIMAL, SqlType.DECIMAL);
    assertThat(cols.get(6).nativeType()).isEqualTo("TIMESTAMP(6) WITH TIME ZONE");
    assertThat(cols).noneMatch(MetaColumn::hidden);
  }

  @Test
  void numberPrecisionWithoutScaleIsInteger() {
    var t = table("T", List.of(
        new RawColumn("A", "NUMBER", null, 10, null, true, null),
        new RawColumn("B", "NUMBER", null, null, null, true, null),
        new RawColumn("C", "NUMBER", null, null, 0, true, null)));
    var cols = run(List.of(t), List.of()).model().tables().get(0).columns();
    assertThat(cols.stream().map(MetaColumn::type))
        .containsExactly(SqlType.INTEGER, SqlType.DECIMAL, SqlType.INTEGER);
  }

  @Test
  void lowerCaseConventionColumnIsDetected() {
    var t = table("T", List.of(num("ID", false), str("assure_r_personne")), "ID");
    var r = run(List.of(personne(), t), List.of());
    assertThat(r.model().links()).hasSize(1);
    assertThat(r.model().links().get(0).toTable()).isEqualTo("PERSONNE");
  }

  @Test
  void conventionLinkInsidePkIsComposition() {
    var t = table("T", List.of(num("ID", false), col("P_R_PERSONNE", "NUMBER", false, null)),
        "ID", "P_R_PERSONNE");
    var r = run(List.of(personne(), t), List.of());
    assertThat(r.model().linksFrom("T").get(0).kind()).isEqualTo(LinkKind.COMPOSITION);
  }

  @Test
  void tableWithoutPkWarns() {
    var j = table("JOURNAL_EDITION", List.of(str("TEXTE")));
    var r = run(List.of(j), List.of());
    assertThat(r.model().tables().get(0).primaryKey()).isEmpty();
    assertThat(r.warnings())
        .contains("Table JOURNAL_EDITION sans clé primaire : lignes non ouvrables");
  }

  @Test
  void displayColumns() {
    var r = run(List.of(personne()), List.of());
    assertThat(r.model().table("PERSONNE").orElseThrow().displayColumns())
        .containsExactly("NOM", "PRENOM");
  }

  @Test
  void displayColumnsSkipLinkColumnsAndFallBackToPk() {
    var r = run(List.of(personne(), contrat()), List.of());
    assertThat(r.model().table("CONTRAT").orElseThrow().displayColumns()).containsExactly("NUM_CTR");
  }

  private static MetaModel demo() {
    java.nio.file.Path ddl = java.nio.file.Path.of("../../clients/demo/ddl/historique_assurance_vie.sql");
    return new Detector().detect(new fr.portailgen.core.ddl.OracleDdlReader().read(ddl), "demo").model();
  }

  @Test
  void defaultListColumnsStartWithDisplayAndSkipLinkAndTechnicalKey() {
    MetaTable p = demo().table("PERSONNE").orElseThrow();
    assertThat(p.listColumns()).containsExactly("NOM", "PRENOM", "DT_NAISS", "DT_DECES");
  }

  @Test
  void defaultListColumnsCappedAtSix() {
    List<RawColumn> cols = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      cols.add(str("C" + i));
    }
    var r = run(List.of(table("T", cols, "C0")), List.of());
    // C0 est la clé : display = C1, C2 ; liste complétée jusqu'à 5 colonnes.
    assertThat(r.model().table("T").orElseThrow().listColumns()).hasSize(5).startsWith("C1", "C2");
  }

  @Test
  void defaultSearchColumnsArePkDisplayAndNamedTextColumns() {
    assertThat(demo().table("PERSONNE").orElseThrow().searchColumns())
        .containsExactly("ID_PERSONNE", "NOM", "PRENOM");
    assertThat(demo().table("CONTRAT").orElseThrow().searchColumns()).contains("NUM_CTR");
    assertThat(demo().table("JOURNAL_EDITION").orElseThrow().searchColumns()).doesNotContain("DT_EDITION");
  }
}
