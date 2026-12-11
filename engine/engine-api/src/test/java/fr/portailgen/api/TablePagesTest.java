package fr.portailgen.api;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.SqlType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TablePagesTest {

  static MetaColumn col(String n, SqlType t) {
    return new MetaColumn(n, "L-" + n, t, "X", null, null, null, true, false);
  }

  final MetaTable personne = new MetaTable("PERSONNE", "Personne",
      List.of(col("ID", SqlType.INTEGER), col("NOM", SqlType.STRING)), List.of("ID"), List.of("NOM"));
  final MetaTable contrat = new MetaTable("CONTRAT", "Contrat",
      List.of(col("NUM", SqlType.STRING), col("ASSURE", SqlType.INTEGER), col("DT", SqlType.DATE)),
      List.of("NUM"), List.of("NUM"), List.of("NUM", "ASSURE", "DT"), List.of("NUM"), null);
  final MetaLink link = new MetaLink("CONTRAT(ASSURE)->PERSONNE", "CONTRAT", List.of("ASSURE"), "PERSONNE",
      List.of("ID"), LinkKind.REFERENCE, LinkSource.NAMING_CONVENTION, 0.9);
  final TablePages pages = new TablePages(new MetaModel("x", List.of(personne, contrat), List.of(link), "PERSONNE"));

  @Test
  void columnsFollowListColumnsAndRowsAlignWithThem() {
    assertThat(pages.columns(contrat)).extracting("name", "label", "type")
        .containsExactly(org.assertj.core.groups.Tuple.tuple("NUM", "L-NUM", "STRING"),
            org.assertj.core.groups.Tuple.tuple("ASSURE", "L-ASSURE", "INTEGER"),
            org.assertj.core.groups.Tuple.tuple("DT", "L-DT", "DATE"));
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("NUM", "C1");
    row.put("ASSURE", 7L);
    row.put("DT", null);
    var s = pages.summary(contrat, row);
    assertThat(s.values()).hasSize(3);
    assertThat(s.values().get(0).value()).isEqualTo("C1");
    assertThat(s.values().get(0).link()).isNull();
    assertThat(s.values().get(1).value()).isEqualTo(7L);
    assertThat(s.values().get(1).link().table()).isEqualTo("PERSONNE");
    assertThat(s.values().get(1).link().id()).isEqualTo(RowId.encode(List.of(7L)));
    assertThat(s.values().get(2).value()).isNull();
    assertThat(s.id()).isEqualTo(RowId.encode(List.of("C1")));
  }

  @Test
  void shortcutPrefixesViaLabelOnLabelCollision() {
    MetaColumn viaDate = new MetaColumn("V_DDEB", "Date", SqlType.DATE, "X", null, null, null, true, false);
    MetaColumn targetDate = new MetaColumn("T_DATE", "Date", SqlType.DATE, "X", null, null, null, true, false);
    MetaTable via = new MetaTable("VIA", "Rôle", List.of(col("V_ID", SqlType.INTEGER), viaDate),
        List.of("V_ID"), List.of("V_ID"));
    MetaTable target = new MetaTable("CIBLE", "Cible", List.of(col("T_ID", SqlType.INTEGER), targetDate),
        List.of("T_ID"), List.of("T_ID"), List.of("T_ID", "T_DATE"), List.of("T_ID"), null);
    TablePages tp = new TablePages(new MetaModel("x", List.of(via, target), List.of(), "CIBLE"));
    var s = new fr.portailgen.core.model.MetaShortcut("id", "CIBLE", "VIA", "V_R", "V_C", "CIBLE", "Liste",
        List.of("V_DDEB", "V_ID"));
    var page = tp.shortcutPage(s, new Page<>(List.of(), 0, 20, 0));
    assertThat(page.columns()).extracting("label").containsExactly("Rôle : Date", "L-V_ID", "L-T_ID", "Date");
  }

  private static MetaTable person(List<String> display, List<String> list) {
    return new MetaTable("PERSONNE", "Personne", List.of(col("ID", SqlType.INTEGER), col("NOM", SqlType.STRING),
        col("PRENOM", SqlType.STRING), col("VILLE", SqlType.STRING)), List.of("ID"), display, list, List.of(),
        null);
  }

  private static TablePages pagesOf(MetaTable t) {
    return new TablePages(new MetaModel("x", List.of(t), List.of(), "PERSONNE"));
  }

  @Test
  void colonnesOuvrantes() {
    List<String> list = List.of("ID", "NOM", "PRENOM", "VILLE");
    assertThat(pagesOf(person(List.of("NOM", "PRENOM"), list)).columns(person(List.of("NOM", "PRENOM"), list)))
        .extracting("opens").containsExactly(false, true, true, false);
    MetaTable outside = person(List.of("AUTRE"), list);
    assertThat(pagesOf(outside).columns(outside)).extracting("opens").containsExactly(true, false, false, false);
  }

  @Test
  void libelleDeCode() {
    MetaColumn fam = new MetaColumn("FAM", "Famille", SqlType.STRING, "X", null, null, null, true, false,
        Map.of("FV1", "Famille vie"));
    MetaTable t = new MetaTable("T", "T", List.of(col("ID", SqlType.INTEGER), fam), List.of("ID"), List.of("ID"),
        List.of("ID", "FAM"), List.of(), null);
    TablePages tp = pagesOf(t);
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("ID", 1L);
    row.put("FAM", "FV1");
    var cell = tp.summary(t, row).values().get(1);
    assertThat(cell.text()).isEqualTo("Famille vie");
    assertThat(cell.value()).isEqualTo("FV1");
    row.put("FAM", "FV9");
    assertThat(tp.summary(t, row).values().get(1).text()).isNull();
  }

  @Test
  void nullLinkValueGivesNoLink() {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("NUM", "C1");
    row.put("ASSURE", null);
    assertThat(pages.summary(contrat, row).values().get(1).link()).isNull();
  }
}
