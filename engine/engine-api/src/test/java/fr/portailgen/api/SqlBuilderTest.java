package fr.portailgen.api;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.SqlType;
import java.util.List;
import org.junit.jupiter.api.Test;

class SqlBuilderTest {

  static MetaColumn col(String n, SqlType t, boolean hidden) {
    return new MetaColumn(n, n, t, "X", null, null, null, true, hidden);
  }

  final MetaTable contrat = new MetaTable("CONTRAT", "Contrat",
      List.of(col("NUM_CTR", SqlType.STRING, false), col("ASSURE_R_PERSONNE", SqlType.INTEGER, false),
          col("DT_EFF_CTR", SqlType.DATE, false)),
      List.of("NUM_CTR"), List.of());

  @Test
  void quotesIdentifiersAndBindsValues() {
    var q = new SqlBuilder().selectById(contrat);
    assertThat(q.sql()).isEqualTo(
        "SELECT \"NUM_CTR\", \"ASSURE_R_PERSONNE\", \"DT_EFF_CTR\" FROM \"CONTRAT\" WHERE \"NUM_CTR\" = ?");
    assertThat(q.paramColumns()).containsExactly("NUM_CTR");
  }

  @Test
  void hiddenColumnsNotSelectedButPkIs() {
    var t = new MetaTable("T", "T", List.of(col("A", SqlType.STRING, true), col("B", SqlType.STRING, true),
        col("C", SqlType.STRING, false)), List.of("A"), List.of());
    assertThat(new SqlBuilder().selectPage(t, 0, 20).sql())
        .isEqualTo("SELECT \"A\", \"C\" FROM \"T\" ORDER BY \"A\" LIMIT ? OFFSET ?");
  }

  @Test
  void doublesQuotesAndOrdersByFirstColumnWithoutPk() {
    var t = new MetaTable("we\"ird", "T", List.of(col("a\"b", SqlType.STRING, false)), List.of(), List.of());
    assertThat(new SqlBuilder().selectPage(t, 2, 10).sql())
        .isEqualTo("SELECT \"a\"\"b\" FROM \"we\"\"ird\" ORDER BY \"a\"\"b\" LIMIT ? OFFSET ?");
  }

  @Test
  void childrenFilterOnChildSide() {
    var link = new MetaLink("CONTRAT(ASSURE_R_PERSONNE)->PERSONNE", "CONTRAT", List.of("ASSURE_R_PERSONNE"),
        "PERSONNE", List.of("ID"), LinkKind.REFERENCE, LinkSource.NAMING_CONVENTION, 0.9);
    var b = new SqlBuilder();
    var q = b.selectChildren(contrat, link, 0, 20);
    assertThat(q.sql()).isEqualTo("SELECT \"NUM_CTR\", \"ASSURE_R_PERSONNE\", \"DT_EFF_CTR\" FROM \"CONTRAT\""
        + " WHERE \"ASSURE_R_PERSONNE\" = ? ORDER BY \"NUM_CTR\" LIMIT ? OFFSET ?");
    assertThat(q.paramColumns()).containsExactly("ASSURE_R_PERSONNE");
    var c = b.countChildren(contrat, link);
    assertThat(c.sql()).isEqualTo("SELECT COUNT(*) FROM \"CONTRAT\" WHERE \"ASSURE_R_PERSONNE\" = ?");
    assertThat(c.paramColumns()).containsExactly("ASSURE_R_PERSONNE");
  }

  @Test
  void schemaQualifiesEveryTableReference() {
    var b = new SqlBuilder(null, "hist");
    assertThat(b.selectById(contrat).sql()).contains("FROM \"hist\".\"CONTRAT\" WHERE");
    assertThat(b.selectPage(contrat, 0, 20).sql()).contains("FROM \"hist\".\"CONTRAT\" ORDER");
    assertThat(b.countAll(contrat).sql()).isEqualTo("SELECT COUNT(*) FROM \"hist\".\"CONTRAT\"");
    assertThat(new SqlBuilder(null, "a\"b").countAll(contrat).sql()).contains("\"a\"\"b\".\"CONTRAT\"");
    assertThat(new SqlBuilder().countAll(contrat).sql()).isEqualTo("SELECT COUNT(*) FROM \"CONTRAT\"");
  }

  @Test
  void hiddenLinkColumnsAreStillSelected() {
    var t = new MetaTable("T", "T", List.of(col("A", SqlType.STRING, false), col("FK", SqlType.INTEGER, true),
        col("H", SqlType.STRING, true)), List.of("A"), List.of());
    var link = new MetaLink("T(FK)->P", "T", List.of("FK"), "P", List.of("ID"), LinkKind.REFERENCE,
        LinkSource.NAMING_CONVENTION, 0.9);
    var model = new fr.portailgen.core.model.MetaModel("x", List.of(t), List.of(link), "T");
    assertThat(new SqlBuilder(model, null).selectPage(t, 0, 20).sql())
        .isEqualTo("SELECT \"A\", \"FK\" FROM \"T\" ORDER BY \"A\" LIMIT ? OFFSET ?");
  }

  @Test
  void keylessTableOrdersByAllSelectedColumns() {
    var t = new MetaTable("K", "K", List.of(col("A", SqlType.STRING, false), col("B", SqlType.STRING, false),
        col("H", SqlType.STRING, true)), List.of(), List.of());
    assertThat(new SqlBuilder().selectPage(t, 0, 20).sql())
        .isEqualTo("SELECT \"A\", \"B\" FROM \"K\" ORDER BY \"A\", \"B\" LIMIT ? OFFSET ?");
  }

  final MetaTable personne = new MetaTable("PERSONNE", "Personne",
      List.of(col("ID_PERSONNE", SqlType.INTEGER, false), col("NOM", SqlType.STRING, false),
          col("PRENOM", SqlType.STRING, false), col("DT_NAISS", SqlType.DATE, false),
          col("DT_DECES", SqlType.DATE, true)),
      List.of("ID_PERSONNE"), List.of("NOM", "PRENOM"), List.of("NOM", "PRENOM", "DT_NAISS"),
      List.of("ID_PERSONNE", "NOM", "PRENOM"), new fr.portailgen.core.model.MetaBadge("DT_DECES", "Décédé"));

  @Test
  void searchClauseQuotesColumnsAndBindsTerms() {
    var c = new SqlBuilder().searchClause(personne, List.of("Dupont", "jean"), "Dupont jean");
    assertThat(c.sql()).contains("lower(translate(\"NOM\", ").contains(") LIKE ? ESCAPE '\\'")
        .doesNotContain("upont").doesNotContain("jean");
    assertThat(c.sql()).contains(") AND (");
    assertThat(c.params()).containsExactly("Dupont", "%dupont%", "%dupont%", "jean", "%jean%",
        "%jean%");
  }

  @Test
  void numericSearchColumnUsesEquality() {
    var c = new SqlBuilder().searchClause(personne, List.of("12"), "12");
    assertThat(c.sql()).contains("CAST(\"ID_PERSONNE\" AS TEXT) = ?");
    assertThat(c.params()).containsExactly("12", "%12%", "%12%");
  }

  @Test
  void searchPageSelectsListAndBadgeColumnsAndOrdersByRankThenKey() {
    var b = new SqlBuilder();
    var c = b.searchClause(personne, List.of("dupont"), "dupont");
    String sql = b.selectSearchPage(personne, c).sql();
    assertThat(sql).contains("\"DT_DECES\"").contains("ORDER BY CASE WHEN").endsWith(
        "\"ID_PERSONNE\" LIMIT ? OFFSET ?").doesNotContain("dupont");
    assertThat(b.countSearch(personne, c).sql()).startsWith("SELECT COUNT(*) FROM \"PERSONNE\" WHERE ");
  }

  @Test
  void shortcutJoinsViaAndTargetWithOneBoundValue() {
    var p = new MetaTable("PEPERSON", "Personne", List.of(col("ID", SqlType.INTEGER, false)), List.of("ID"), List.of());
    var target = new MetaTable("CESTI", "Souscription",
        List.of(col("ID", SqlType.INTEGER, false), col("NUM", SqlType.STRING, false)), List.of("ID"), List.of("NUM"));
    var via = new MetaTable("CLADRROL", "Rôle", List.of(col("ID", SqlType.INTEGER, false), col("R_P", SqlType.INTEGER, false),
        col("R_S", SqlType.INTEGER, false), col("DDEB", SqlType.DATE, false)), List.of("ID"), List.of());
    var s = new fr.portailgen.core.model.MetaShortcut("id", "PEPERSON", "CLADRROL", "R_P", "R_S", "CESTI",
        "Souscriptions", List.of("DDEB"));
    var b = new SqlBuilder(null, "hist");
    var q = b.selectShortcut(s, via, target, 0, 20);
    assertThat(q.sql()).isEqualTo("SELECT t.\"ID\", t.\"NUM\", v.\"DDEB\" AS \"via:DDEB\""
        + " FROM \"hist\".\"CLADRROL\" v JOIN \"hist\".\"CESTI\" t ON t.\"ID\" = v.\"R_S\""
        + " WHERE v.\"R_P\" = ? ORDER BY t.\"ID\", v.\"ID\" LIMIT ? OFFSET ?");
    assertThat(q.sql().chars().filter(ch -> ch == '?').count()).isEqualTo(3);
    assertThat(q.paramColumns()).containsExactly("R_P");
    var c = b.countShortcut(s, via, target);
    assertThat(c.sql()).isEqualTo("SELECT COUNT(*) FROM \"hist\".\"CLADRROL\" v JOIN \"hist\".\"CESTI\" t"
        + " ON t.\"ID\" = v.\"R_S\" WHERE v.\"R_P\" = ?");
    assertThat(c.sql().chars().filter(ch -> ch == '?').count()).isEqualTo(1);
  }
}
