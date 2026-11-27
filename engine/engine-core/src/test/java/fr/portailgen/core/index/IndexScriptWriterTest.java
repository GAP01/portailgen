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
  void longNamesAreTruncatedTo63() {
    String longCol = "C".repeat(70);
    MetaTable t = new MetaTable("T", "T", List.of(col("ID", SqlType.INTEGER), col(longCol, SqlType.INTEGER)),
        List.of("ID"), List.of("ID"));
    MetaLink l = new MetaLink("T(" + longCol + ")->T", "T", List.of(longCol), "T", List.of("ID"),
        LinkKind.REFERENCE, LinkSource.MANUAL, 1);
    String sql = new IndexScriptWriter().write(new MetaModel("x", List.of(t), List.of(l), "T"), null);
    assertThat(sql).contains("\"ix_T_" + "C".repeat(63 - 5) + "\"");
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
