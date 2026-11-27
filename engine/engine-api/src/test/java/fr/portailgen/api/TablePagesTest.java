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
  void nullLinkValueGivesNoLink() {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("NUM", "C1");
    row.put("ASSURE", null);
    assertThat(pages.summary(contrat, row).values().get(1).link()).isNull();
  }
}
