package fr.portailgen.core.overrides;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.detect.AnalysisReport;
import fr.portailgen.core.model.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OverridesMergerTest {

  private static MetaColumn col(String n) {
    return new MetaColumn(n, n, SqlType.STRING, "VARCHAR2", 10, null, null, true, false);
  }

  private static AnalysisReport detected() {
    MetaTable personne = new MetaTable("PERSONNE", "Personne", List.of(col("ID")), List.of("ID"), List.of("ID"));
    MetaTable contrat = new MetaTable("CONTRAT", "Contrat",
        List.of(col("NUM_CTR"), col("DT_TERME")), List.of("NUM_CTR"), List.of("NUM_CTR"));
    MetaTable versement = new MetaTable("VERSEMENT", "Versement", List.of(col("NUM_CTR")), List.of(), List.of());
    List<String> c = List.of("NUM_CTR");
    MetaLink l = new MetaLink(MetaLink.idOf("VERSEMENT", c, "CONTRAT"), "VERSEMENT", c, "CONTRAT",
        c, LinkKind.REFERENCE, LinkSource.NAMING_CONVENTION, 0.8);
    return new AnalysisReport(new MetaModel("src", List.of(personne, contrat, versement), List.of(l), null),
        List.of("avertissement initial"));
  }

  private static Overrides base() {
    return new Overrides("PERSONNE",
        Map.of("CONTRAT", new Overrides.TableOverride("Contrat X", List.of("DT_TERME"),
            Map.of("DT_TERME", new Overrides.ColumnOverride("Date de terme", true)), null, null, null)),
        Map.of("VERSEMENT(NUM_CTR)->CONTRAT", new Overrides.LinkOverride(LinkKind.COMPOSITION)),
        List.of(), List.of());
  }

  @Test
  void overrideWinsOverDetection() {
    AnalysisReport r = new OverridesMerger().merge(detected(), base());
    MetaModel m = r.model();
    assertThat(m.centralTable()).isEqualTo("PERSONNE");
    MetaTable t = m.table("CONTRAT").orElseThrow();
    assertThat(t.label()).isEqualTo("Contrat X");
    assertThat(t.displayColumns()).containsExactly("DT_TERME");
    MetaColumn c = t.columns().stream().filter(x -> x.name().equals("DT_TERME")).findFirst().orElseThrow();
    assertThat(c.label()).isEqualTo("Date de terme");
    assertThat(c.hidden()).isTrue();
    MetaLink l = m.links().get(0);
    assertThat(l.kind()).isEqualTo(LinkKind.COMPOSITION);
    assertThat(l.source()).isEqualTo(LinkSource.NAMING_CONVENTION);
    assertThat(l.confidence()).isEqualTo(0.8);
    assertThat(r.warnings()).containsExactly("avertissement initial");
  }

  @Test
  void unknownKeyFailsInsteadOfBeingDropped(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("o.json");
    Files.writeString(f, "{\"centralTabel\": \"PERSONNE\"}");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> Overrides.read(f))
        .isInstanceOf(tools.jackson.databind.exc.UnrecognizedPropertyException.class)
        .hasMessageContaining("centralTabel");
  }

  @Test
  void reanalysisKeepsOverrides() {
    OverridesMerger merger = new OverridesMerger();
    AnalysisReport a = merger.merge(detected(), base());
    AnalysisReport b = merger.merge(detected(), base());
    assertThat(b).isEqualTo(a);
    assertThat(b.model().centralTable()).isEqualTo("PERSONNE");
  }

  @Test
  void extraAndRemovedLinks() {
    Overrides o = new Overrides(null, null, null,
        List.of(new Overrides.ExtraLink("VERSEMENT", List.of("NUM_CTR"), "PERSONNE", List.of(), LinkKind.REFERENCE)),
        List.of("VERSEMENT(NUM_CTR)->CONTRAT"));
    AnalysisReport r = new OverridesMerger().merge(detected(), o);
    assertThat(r.model().links()).hasSize(1);
    MetaLink l = r.model().links().get(0);
    assertThat(l.id()).isEqualTo("VERSEMENT(NUM_CTR)->PERSONNE");
    assertThat(l.source()).isEqualTo(LinkSource.MANUAL);
    assertThat(l.confidence()).isEqualTo(1.0);
    assertThat(l.toColumns()).containsExactly("ID");
  }

  @Test
  void extraLinkReplacesExistingAndBadOnesAreSkipped() {
    Overrides o = new Overrides(null, null, null, List.of(
        new Overrides.ExtraLink("VERSEMENT", List.of("NUM_CTR"), "CONTRAT", List.of("NUM_CTR"), LinkKind.COMPOSITION),
        new Overrides.ExtraLink("CONTRAT", List.of("NUM_CTR"), "VERSEMENT", List.of(), LinkKind.REFERENCE),
        new Overrides.ExtraLink("CONTRAT", List.of("ZZ"), "PERSONNE", List.of(), LinkKind.REFERENCE)),
        null);
    AnalysisReport r = new OverridesMerger().merge(detected(), o);
    assertThat(r.model().links()).hasSize(1);
    assertThat(r.model().links().get(0).source()).isEqualTo(LinkSource.MANUAL);
    assertThat(r.warnings()).hasSize(3); // initial + 2
  }

  @Test
  void staleOverridesAreWarnings() {
    Overrides o = new Overrides("INCONNUE",
        Map.of("ANCIENNE", new Overrides.TableOverride("X", null, null, null, null, null),
            "CONTRAT", new Overrides.TableOverride(null, null,
                Map.of("X", new Overrides.ColumnOverride("Y", null)), null, null, null)),
        Map.of("A(B)->C", new Overrides.LinkOverride(LinkKind.COMPOSITION)),
        List.of(), List.of());
    AnalysisReport r = new OverridesMerger().merge(detected(), o);
    assertThat(r.warnings()).hasSize(5); // initial + centralTable + 3
    assertThat(r.warnings().stream().filter(w -> w.contains("ANCIENNE") || w.contains("CONTRAT.X")
        || w.contains("A(B)->C")).count()).isEqualTo(3);
    assertThat(r.model().centralTable()).isNull();
  }

  @Test
  void readToleratesMissingFileAndSections(@TempDir Path dir) throws Exception {
    Overrides none = Overrides.read(dir.resolve("absent.json"));
    assertThat(none.tables()).isEmpty();
    assertThat(none.extraLinks()).isEmpty();
    Path f = dir.resolve("o.json");
    Files.writeString(f, "{\"centralTable\":\"PERSONNE\"}");
    Overrides o = Overrides.read(f);
    assertThat(o.centralTable()).isEqualTo("PERSONNE");
    assertThat(o.links()).isEmpty();
    assertThat(o.removedLinks()).isEmpty();
  }

  private static Overrides tableOverride(Overrides.TableOverride to) {
    return new Overrides(null, Map.of("PERSONNE", to), null, null, null);
  }

  @Test
  void overridesListSearchColumnsAndBadge() {
    var badge = new MetaBadge("ID", "Décédé le {value}");
    var o = tableOverride(new Overrides.TableOverride(null, null, null, List.of("ID"), List.of(), badge));
    AnalysisReport r = new OverridesMerger().merge(detected(), o);
    MetaTable t = r.model().table("PERSONNE").orElseThrow();
    assertThat(t.listColumns()).containsExactly("ID");
    assertThat(t.searchColumns()).isEmpty();
    assertThat(t.badge()).isEqualTo(badge);
    assertThat(r.warnings()).containsExactly("avertissement initial");
  }

  @Test
  void overriddenDisplayColumnsLeadDetectedListColumns() {
    MetaTable contrat = new MetaTable("CONTRAT", "Contrat", List.of(col("CD_PRODUIT"), col("NUM_CTR"), col("DT_TERME")),
        List.of("NUM_CTR"), List.of("CD_PRODUIT"), List.of("CD_PRODUIT", "NUM_CTR", "DT_TERME"), List.of(), null);
    AnalysisReport in = new AnalysisReport(new MetaModel("src", List.of(contrat), List.of(), null), List.of());
    var o = new Overrides(null, Map.of("CONTRAT",
        new Overrides.TableOverride(null, List.of("NUM_CTR"), null, null, null, null)), null, null, null);
    MetaTable t = new OverridesMerger().merge(in, o).model().table("CONTRAT").orElseThrow();
    assertThat(t.listColumns()).containsExactly("NUM_CTR", "CD_PRODUIT", "DT_TERME");
  }

  private static AnalysisReport contratWithDetectedLists() {
    MetaTable contrat = new MetaTable("CONTRAT", "Contrat",
        List.of(col("NUM_CTR"), col("CD_PRODUIT"), col("SECRET"), col("A"), col("B"), col("C"), col("D")),
        List.of("NUM_CTR"), List.of("CD_PRODUIT"),
        List.of("CD_PRODUIT", "NUM_CTR", "SECRET", "A", "B", "C", "D"), List.of("NUM_CTR", "SECRET"), null);
    return new AnalysisReport(new MetaModel("src", List.of(contrat), List.of(), null), List.of());
  }

  private static Overrides contratOverride(List<String> display, List<String> list, List<String> search) {
    return new Overrides(null, Map.of("CONTRAT", new Overrides.TableOverride(null, display,
        Map.of("SECRET", new Overrides.ColumnOverride(null, true)), list, search, null)), null, null, null);
  }

  @Test
  void columnsHiddenByOverrideLeaveDetectedListAndSearchColumns() {
    AnalysisReport r = new OverridesMerger().merge(contratWithDetectedLists(), contratOverride(null, null, null));
    MetaTable t = r.model().table("CONTRAT").orElseThrow();
    assertThat(t.listColumns()).containsExactly("CD_PRODUIT", "NUM_CTR", "A", "B", "C", "D");
    assertThat(t.searchColumns()).containsExactly("NUM_CTR");
    assertThat(r.warnings()).isEmpty();
  }

  @Test
  void hiddenColumnsAreDroppedBeforeDisplayFirstCapAtSix() {
    AnalysisReport r = new OverridesMerger().merge(contratWithDetectedLists(),
        contratOverride(List.of("NUM_CTR"), null, null));
    MetaTable t = r.model().table("CONTRAT").orElseThrow();
    assertThat(t.listColumns()).containsExactly("NUM_CTR", "CD_PRODUIT", "A", "B", "C", "D");
  }

  @Test
  void explicitListAndSearchColumnsWinEvenWhenHiddenWithWarning() {
    AnalysisReport r = new OverridesMerger().merge(contratWithDetectedLists(),
        contratOverride(List.of("NUM_CTR"), List.of("SECRET", "NUM_CTR"), List.of("SECRET")));
    MetaTable t = r.model().table("CONTRAT").orElseThrow();
    assertThat(t.listColumns()).containsExactly("SECRET", "NUM_CTR");
    assertThat(t.searchColumns()).containsExactly("SECRET");
    assertThat(r.warnings()).hasSize(2).allMatch(w -> w.contains("SECRET") && w.contains("masquée"));
  }

  @Test
  void unknownColumnsInListSearchOrBadgeAreIgnoredWithWarning() {
    var o = tableOverride(new Overrides.TableOverride(null, null, null, List.of("XX"), List.of("XX"),
        new MetaBadge("XX", "{value}")));
    AnalysisReport r = new OverridesMerger().merge(detected(), o);
    MetaTable t = r.model().table("PERSONNE").orElseThrow();
    assertThat(t.listColumns()).containsExactly("ID");
    assertThat(t.searchColumns()).isEmpty();
    assertThat(t.badge()).isNull();
    assertThat(r.warnings().stream().filter(w -> w.contains("XX")).count()).isEqualTo(3);
  }

  @Test
  void unknownKeyInTableOverrideIsRejected(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("o.json");
    Files.writeString(f, "{\"tables\":{\"PERSONNE\":{\"listColums\":[]}}}");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> Overrides.read(f))
        .isInstanceOf(tools.jackson.databind.exc.UnrecognizedPropertyException.class)
        .hasMessageContaining("listColums");
  }

  // ---- raccourcis et indications de génération ----

  private static MetaColumn typed(String n, SqlType type) {
    return new MetaColumn(n, n, type, "X", null, null, null, true, false);
  }

  private static MetaLink link(String from, String col, String to) {
    return new MetaLink(MetaLink.idOf(from, List.of(col), to), from, List.of(col), to, List.of("ID"),
        LinkKind.REFERENCE, LinkSource.NAMING_CONVENTION, 0.8);
  }

  private static AnalysisReport shortcutModel(boolean targetHasPk) {
    MetaTable p = new MetaTable("P", "Personne", List.of(typed("ID", SqlType.STRING), typed("NOM", SqlType.STRING),
        typed("NAISS", SqlType.DATE)), List.of("ID"), List.of("NOM"));
    MetaTable v = new MetaTable("V", "Rôle", List.of(typed("V_R_P", SqlType.STRING), typed("V_R_C", SqlType.STRING),
        typed("V_DDEB", SqlType.DATE), typed("V_AUTRE", SqlType.STRING)), List.of(), List.of());
    MetaTable c = new MetaTable("C", "Souscription", List.of(typed("ID", SqlType.STRING)),
        targetHasPk ? List.of("ID") : List.of(), List.of());
    return new AnalysisReport(new MetaModel("src", List.of(p, v, c),
        List.of(link("V", "V_R_P", "P"), link("V", "V_R_C", "C")), null), List.of());
  }

  private static Overrides withShortcut(Overrides.ShortcutOverride s) {
    return new Overrides(null, null, null, null, null, List.of(s));
  }

  private static Overrides.ShortcutOverride sc(String table, String via, String from, String to, String label,
      List<String> viaColumns) {
    return new Overrides.ShortcutOverride(table, via, from, to, label, viaColumns);
  }

  @Test
  void raccourciValide() {
    AnalysisReport r = new OverridesMerger().merge(shortcutModel(true),
        withShortcut(sc("P", "V", "V_R_P", "V_R_C", "Contrats", List.of("V_DDEB"))));
    assertThat(r.model().shortcuts()).containsExactly(new MetaShortcut(
        MetaShortcut.idOf("P", "V", "V_R_P", "V_R_C"), "P", "V", "V_R_P", "V_R_C", "C", "Contrats",
        List.of("V_DDEB")));
    assertThat(r.model().shortcutsFrom("P")).hasSize(1);
    assertThat(r.model().shortcutsFrom("C")).isEmpty();
    assertThat(MetaShortcut.idOf("P", "V", "V_R_P", "V_R_C")).isEqualTo("P>V(V_R_P,V_R_C)");
    assertThat(r.warnings()).isEmpty();
  }

  private void assertOrphan(Overrides.ShortcutOverride s, boolean targetHasPk) {
    AnalysisReport r = new OverridesMerger().merge(shortcutModel(targetHasPk), withShortcut(s));
    assertThat(r.model().shortcuts()).isEmpty();
    assertThat(r.warnings()).hasSize(1);
    assertThat(r.warnings().get(0)).contains(MetaShortcut.idOf(s.table(), s.via(), s.fromColumn(), s.toColumn()));
  }

  @Test
  void raccourciOrphelin() {
    assertOrphan(sc("X", "V", "V_R_P", "V_R_C", null, null), true);
    assertOrphan(sc("P", "X", "V_R_P", "V_R_C", null, null), true);
    assertOrphan(sc("P", "V", "V_DDEB", "V_R_C", null, null), true);
    assertOrphan(sc("P", "V", "V_R_P", "V_DDEB", null, null), true);
    assertOrphan(sc("P", "V", "V_R_P", "V_R_C", null, null), false);
  }

  @Test
  void raccourciColonneViaInconnueRetiree() {
    AnalysisReport r = new OverridesMerger().merge(shortcutModel(true),
        withShortcut(sc("P", "V", "V_R_P", "V_R_C", "L", List.of("V_DDEB", "NOPE"))));
    assertThat(r.model().shortcuts()).hasSize(1);
    assertThat(r.model().shortcuts().get(0).viaColumns()).containsExactly("V_DDEB");
    assertThat(r.warnings()).hasSize(1);
    assertThat(r.warnings().get(0)).contains("NOPE").contains(MetaShortcut.idOf("P", "V", "V_R_P", "V_R_C"));
  }

  @Test
  void labelParDefaut() {
    AnalysisReport r = new OverridesMerger().merge(shortcutModel(true),
        withShortcut(sc("P", "V", "V_R_P", "V_R_C", null, null)));
    assertThat(r.model().shortcuts().get(0).label()).isEqualTo("Souscription");
    assertThat(r.model().shortcuts().get(0).viaColumns()).isEmpty();
  }

  private static Overrides fakeOn(String table, String col, Overrides.ColumnOverride co) {
    return new Overrides(null, Map.of(table, new Overrides.TableOverride(null, null, Map.of(col, co), null, null,
        null)), null, null, null);
  }

  @Test
  void fakeCompatible() {
    AnalysisReport r = new OverridesMerger().merge(shortcutModel(true),
        fakeOn("P", "NOM", new Overrides.ColumnOverride(null, null, "nom", null)));
    assertThat(r.warnings()).isEmpty();
    assertThat(r.model().seedHints().tables().get("P").columns().get("NOM"))
        .isEqualTo(new MetaSeedHints.ColumnFake("nom", List.of()));
  }

  @Test
  void fakeValuesSansFakeVautCode() {
    AnalysisReport r = new OverridesMerger().merge(shortcutModel(true),
        fakeOn("P", "NOM", new Overrides.ColumnOverride(null, null, null, List.of("A", "B"))));
    assertThat(r.model().seedHints().tables().get("P").columns().get("NOM"))
        .isEqualTo(new MetaSeedHints.ColumnFake("code", List.of("A", "B")));
  }

  @Test
  void fakeIncompatible() {
    AnalysisReport r = new OverridesMerger().merge(shortcutModel(true),
        fakeOn("P", "NAISS", new Overrides.ColumnOverride(null, null, "nom", null)));
    assertThat(r.model().seedHints().tables()).doesNotContainKey("P");
    assertThat(r.warnings()).hasSize(1);
    assertThat(r.warnings().get(0)).contains("P.NAISS").contains("nom");
    AnalysisReport ok = new OverridesMerger().merge(shortcutModel(true),
        fakeOn("P", "NAISS", new Overrides.ColumnOverride(null, null, "dateNaissance", null)));
    assertThat(ok.model().seedHints().tables().get("P").columns()).containsKey("NAISS");
  }

  @Test
  void fakeDateFinColonneDeDebut() {
    AnalysisReport sans = new OverridesMerger().merge(shortcutModel(true),
        fakeOn("P", "NAISS", new Overrides.ColumnOverride(null, null, "dateFin", null)));
    assertThat(sans.warnings()).isEmpty();
    assertThat(sans.model().seedHints().tables().get("P").columns()).containsKey("NAISS");
    for (String debut : List.of("NOM", "ABSENTE")) {
      AnalysisReport r = new OverridesMerger().merge(shortcutModel(true),
          fakeOn("P", "NAISS", new Overrides.ColumnOverride(null, null, "dateFin", List.of(debut))));
      assertThat(r.model().seedHints().tables()).as(debut).doesNotContainKey("P");
      assertThat(r.warnings()).as(debut).hasSize(1);
      assertThat(r.warnings().get(0)).contains("P.NAISS").contains(debut);
    }
  }

  @Test
  void fakeInconnu() {
    AnalysisReport r = new OverridesMerger().merge(shortcutModel(true),
        fakeOn("P", "NOM", new Overrides.ColumnOverride(null, null, "licorne", null)));
    assertThat(r.model().seedHints().tables()).isEmpty();
    assertThat(r.warnings()).hasSize(1);
    assertThat(r.warnings().get(0)).contains("licorne").contains("codePostal").contains("datePassee");
  }

  private static Overrides seedOn(String table, Overrides.SeedOverride so) {
    return new Overrides(null, Map.of(table, new Overrides.TableOverride(null, null, null, null, null, null, so)),
        null, null, null);
  }

  @Test
  void seedMainParent() {
    AnalysisReport r = new OverridesMerger().merge(shortcutModel(true),
        seedOn("V", new Overrides.SeedOverride("V_R_P", 1)));
    assertThat(r.warnings()).isEmpty();
    assertThat(r.model().seedHints().tables().get("V"))
        .isEqualTo(new MetaSeedHints.TableSeed("V_R_P", 1, Map.of()));

    AnalysisReport bad = new OverridesMerger().merge(shortcutModel(true),
        seedOn("V", new Overrides.SeedOverride("V_DDEB", null)));
    assertThat(bad.model().seedHints().tables()).isEmpty();
    assertThat(bad.warnings()).hasSize(1);
    assertThat(bad.warnings().get(0)).contains("V_DDEB");

    AnalysisReport neg = new OverridesMerger().merge(shortcutModel(true),
        seedOn("V", new Overrides.SeedOverride("V_R_P", -1)));
    assertThat(neg.model().seedHints().tables().get("V"))
        .isEqualTo(new MetaSeedHints.TableSeed("V_R_P", null, Map.of()));
    assertThat(neg.warnings()).hasSize(1);
    assertThat(neg.warnings().get(0)).contains("minPerParent");
  }

  @Test
  void nouvellesClesLuesDepuisJson(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("o.json");
    Files.writeString(f, "{\"shortcuts\":[{\"table\":\"P\",\"via\":\"V\",\"fromColumn\":\"a\",\"toColumn\":\"b\","
        + "\"label\":\"L\",\"viaColumns\":[\"c\"]}],\"tables\":{\"V\":{\"seed\":{\"mainParent\":\"a\","
        + "\"minPerParent\":1},\"columns\":{\"c\":{\"fake\":\"code\",\"fakeValues\":[\"X\"]}}}}}");
    Overrides o = Overrides.read(f);
    assertThat(o.shortcuts()).hasSize(1);
    assertThat(o.tables().get("V").seed()).isEqualTo(new Overrides.SeedOverride("a", 1));
    assertThat(o.tables().get("V").columns().get("c").fakeValues()).containsExactly("X");
  }
}
