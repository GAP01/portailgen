package fr.portailgen.core.index;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.SqlType;
import fr.portailgen.core.search.SearchNormalizer;
import java.util.List;
import org.junit.jupiter.api.Test;

class IndexScriptWriterTest {

  private static MetaColumn col(String name, SqlType type) {
    return new MetaColumn(name, name, type, type.name(), null, null, null, true, false);
  }

  private static MetaModel demoModel() {
    MetaTable personne = new MetaTable("PERSONNE", "Personne",
        List.of(col("ID_PERSONNE", SqlType.INTEGER), col("NOM", SqlType.STRING)),
        List.of("ID_PERSONNE"), List.of("NOM"), List.of("NOM"), List.of("ID_PERSONNE", "NOM"), null);
    MetaTable contrat = new MetaTable("CONTRAT", "Contrat",
        List.of(col("NUM_CTR", SqlType.STRING), col("ASSURE_R_PERSONNE", SqlType.INTEGER)),
        List.of("NUM_CTR"), List.of("NUM_CTR"), List.of("NUM_CTR"), List.of("NUM_CTR"), null);
    MetaTable ligne = new MetaTable("LIGNE", "Ligne",
        List.of(col("NUM_CTR", SqlType.STRING), col("RANG", SqlType.INTEGER)),
        List.of("NUM_CTR", "RANG"), List.of("RANG"));
    List<MetaLink> links = List.of(
        new MetaLink("CONTRAT(ASSURE_R_PERSONNE)->PERSONNE", "CONTRAT", List.of("ASSURE_R_PERSONNE"),
            "PERSONNE", List.of("ID_PERSONNE"), LinkKind.REFERENCE, LinkSource.NAMING_CONVENTION, 1),
        new MetaLink("LIGNE(NUM_CTR)->CONTRAT", "LIGNE", List.of("NUM_CTR"), "CONTRAT",
            List.of("NUM_CTR"), LinkKind.COMPOSITION, LinkSource.DECLARED_FK, 1));
    return new MetaModel("test", List.of(personne, contrat, ligne), links, "PERSONNE");
  }

  @Test
  void scriptHasLinkIndexesAndTrigramIndexes() {
    String sql = new IndexScriptWriter().write(demoModel(), null);
    assertThat(sql).contains("CREATE EXTENSION IF NOT EXISTS pg_trgm;");
    assertThat(sql).contains("CREATE INDEX IF NOT EXISTS \"ix_CONTRAT_ASSURE_R_PERSONNE\" ON \"CONTRAT\" (\"ASSURE_R_PERSONNE\");");
    assertThat(sql).contains("USING gin (lower(translate(\"NOM\"");
    assertThat(sql).doesNotContain("gin (lower(translate(\"ID_PERSONNE\"");
    assertThat(sql).startsWith("-- Script à remettre au DBA");
  }

  @Test
  void linkOnPrimaryKeyPrefixIsSkipped() {
    assertThat(new IndexScriptWriter().write(demoModel(), null)).doesNotContain("\"ix_LIGNE_NUM_CTR\"");
  }

  @Test
  void schemaQualifiesTables() {
    assertThat(new IndexScriptWriter().write(demoModel(), "histo")).contains("ON \"histo\".\"CONTRAT\"");
  }

  @Test
  void longNamesStayWithin63BytesAndStayDistinct() {
    String c1 = "C".repeat(60) + "A";
    String c2 = "C".repeat(60) + "B";
    MetaTable t = new MetaTable("T", "T", List.of(col("ID", SqlType.INTEGER), col(c1, SqlType.INTEGER),
        col(c2, SqlType.INTEGER)), List.of("ID"), List.of("ID"));
    List<MetaLink> links = List.of(
        new MetaLink("T(" + c1 + ")->T", "T", List.of(c1), "T", List.of("ID"), LinkKind.REFERENCE,
            LinkSource.MANUAL, 1),
        new MetaLink("T(" + c2 + ")->T", "T", List.of(c2), "T", List.of("ID"), LinkKind.REFERENCE,
            LinkSource.MANUAL, 1));
    String sql = new IndexScriptWriter().write(new MetaModel("x", List.of(t), links, "T"), null);
    List<String> names = sql.lines().filter(l -> l.startsWith("CREATE INDEX"))
        .map(l -> l.substring(l.indexOf('"') + 1, l.indexOf('"', l.indexOf('"') + 1))).toList();
    assertThat(names).hasSize(2).doesNotHaveDuplicates();
    assertThat(names).allSatisfy(n -> assertThat(n.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
        .isLessThanOrEqualTo(63));
  }

  @Test
  void duplicateLinkColumnsEmitOneIndex() {
    MetaTable t = new MetaTable("T", "T", List.of(col("ID", SqlType.INTEGER), col("R", SqlType.INTEGER)),
        List.of("ID"), List.of("ID"));
    List<MetaLink> links = List.of(
        new MetaLink("T(R)->A", "T", List.of("R"), "A", List.of("ID"), LinkKind.REFERENCE, LinkSource.MANUAL, 1),
        new MetaLink("T(R)->B", "T", List.of("R"), "B", List.of("ID"), LinkKind.REFERENCE, LinkSource.MANUAL, 1));
    String sql = new IndexScriptWriter().write(new MetaModel("x", List.of(t), links, "T"), null);
    assertThat(sql.lines().filter(l -> l.startsWith("CREATE INDEX"))).hasSize(1);
  }

  @Test
  void deterministic() {
    assertThat(new IndexScriptWriter().write(demoModel(), null))
        .isEqualTo(new IndexScriptWriter().write(demoModel(), null));
  }

  @Test
  void normalizeMatchesSqlMapping() {
    assertThat(SearchNormalizer.normalize("Héloïse ÇA")).isEqualTo("heloise ca");
  }

  @Test
  void escapeLikeEscapesWildcards() {
    assertThat(SearchNormalizer.escapeLike("50%_a\\b")).isEqualTo("50\\%\\_a\\\\b");
  }
}
