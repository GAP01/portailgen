package fr.portailgen.core.ddl;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.raw.RawColumn;
import fr.portailgen.core.raw.RawSchema;
import fr.portailgen.core.raw.RawTable;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OracleDdlReaderTest {

  @TempDir Path tmp;

  private Path fixture(String name) throws URISyntaxException {
    return Path.of(getClass().getClassLoader().getResource(name).toURI());
  }

  private static RawTable table(RawSchema s, String name) {
    return s.tables().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
  }

  private static RawColumn column(RawSchema s, String table, String col) {
    return table(s, table).columns().stream().filter(c -> c.name().equals(col)).findFirst().orElseThrow();
  }

  @Test
  void readsRealWorldExport() throws Exception {
    RawSchema s = new OracleDdlReader().read(fixture("ddl/oracle_export.sql"));
    assertThat(s.tables()).extracting(RawTable::name).containsExactlyInAnyOrder("PERSONNE", "CONTRAT", "BENEFICIAIRE");
    assertThat(table(s, "PERSONNE").schema()).isEqualTo("HISTO");
    assertThat(table(s, "PERSONNE").primaryKey()).containsExactly("NUM_PERS");
    assertThat(column(s, "PERSONNE", "NOM").length()).isEqualTo(100);
    assertThat(column(s, "PERSONNE", "NOM").nullable()).isFalse();
    assertThat(column(s, "PERSONNE", "PRENOM").nullable()).isTrue();
    assertThat(table(s, "CONTRAT").primaryKey()).containsExactly("NUM_CTR");
    assertThat(table(s, "BENEFICIAIRE").primaryKey()).containsExactly("NUM_CTR", "NUM_ORDRE");
    assertThat(column(s, "CONTRAT", "DT_EFF_CTR").comment()).isEqualTo("Date d'effet du contrat");
    assertThat(table(s, "CONTRAT").comment()).isEqualTo("Contrat d'epargne");
    assertThat(column(s, "CONTRAT", "MT_EPARGNE")).extracting(RawColumn::precision, RawColumn::scale).containsExactly(15, 2);
    assertThat(column(s, "BENEFICIAIRE", "QUOTE_PART")).extracting(RawColumn::precision, RawColumn::scale).containsExactly(null, null);
    assertThat(column(s, "CONTRAT", "LIB_CTR").length()).isEqualTo(50);
    assertThat(s.foreignKeys()).hasSize(2);
    assertThat(s.foreignKeys()).anySatisfy(fk -> {
      assertThat(fk.fromTable()).isEqualTo("BENEFICIAIRE");
      assertThat(fk.toTable()).isEqualTo("CONTRAT");
      assertThat(fk.fromColumns()).containsExactly("NUM_CTR");
      assertThat(fk.toColumns()).containsExactly("NUM_CTR");
      assertThat(fk.onDeleteCascade()).isTrue();
    });
    assertThat(s.foreignKeys()).anySatisfy(fk -> {
      assertThat(fk.constraintName()).isEqualTo("FK_CTR_PERS");
      assertThat(fk.fromTable()).isEqualTo("CONTRAT");
      assertThat(fk.toTable()).isEqualTo("PERSONNE");
      assertThat(fk.onDeleteCascade()).isFalse();
    });
    assertThat(s.warnings()).anyMatch(w -> w.contains("SEQUENCE")).anyMatch(w -> w.contains("GRANT"));
    assertThat(s.warnings()).noneMatch(w -> w.contains("PROMPT") || w.contains("SET DEFINE"));
  }

  @Test
  void advancedExportLosesNoTable() throws Exception {
    RawSchema s = new OracleDdlReader().read(fixture("ddl/oracle_export_advanced.sql"));
    assertThat(s.tables()).extracting(RawTable::name).containsExactlyInAnyOrder("DOSSIER", "ECRITURE", "APRES_TRIGGER");
    assertThat(table(s, "DOSSIER").schema()).isEqualTo("HISTO");
    assertThat(table(s, "DOSSIER").columns()).extracting(RawColumn::name)
        .containsExactly("ID", "REF", "STATUT", "DT_CREATION", "HORODATAGE", "MONTANT", "MONTANT_X2", "DOC");
    assertThat(table(s, "DOSSIER").primaryKey()).containsExactly("ID");
    assertThat(column(s, "DOSSIER", "STATUT").comment()).isEqualTo("Statut du dossier (A = actif)");
    assertThat(column(s, "DOSSIER", "STATUT").nullable()).isFalse();
    assertThat(column(s, "DOSSIER", "REF").length()).isEqualTo(16);
    assertThat(column(s, "DOSSIER", "HORODATAGE").nativeType()).startsWith("TIMESTAMP");
    assertThat(column(s, "DOSSIER", "DOC").nativeType()).isEqualTo("CLOB");
    assertThat(column(s, "DOSSIER", "MONTANT")).extracting(RawColumn::precision, RawColumn::scale).containsExactly(null, 0);
    assertThat(table(s, "ECRITURE").columns()).extracting(RawColumn::name)
        .containsExactly("NUM_ECR", "ID_DOSSIER", "DT_ECR", "STATUT");
    assertThat(table(s, "ECRITURE").primaryKey()).containsExactly("NUM_ECR", "DT_ECR");
    assertThat(table(s, "APRES_TRIGGER").primaryKey()).containsExactly("ID");
    assertThat(s.foreignKeys()).singleElement().satisfies(fk -> {
      assertThat(fk.constraintName()).isEqualTo("FK_ECR_DOSSIER");
      assertThat(fk.fromTable()).isEqualTo("ECRITURE");
      assertThat(fk.toTable()).isEqualTo("DOSSIER");
      assertThat(fk.toColumns()).containsExactly("ID");
    });
    assertThat(s.warnings()).noneMatch(w -> w.contains("illisible"));
  }

  @Test
  void sqlPlusCommandsWithoutSemicolonAreNotGluedToNextStatement() throws Exception {
    Path f = tmp.resolve("a.sql");
    Files.writeString(f, """
        WHENEVER SQLERROR EXIT FAILURE
        DEFINE x = y
        CREATE TABLE A (ID NUMBER(1));
        UNDEFINE x
        CONNECT u/p@db
        @autre.sql
        CREATE TABLE B (ID NUMBER(1));
        EXIT
        """);
    RawSchema s = new OracleDdlReader().read(f);
    assertThat(s.tables()).extracting(RawTable::name).containsExactly("A", "B");
    assertThat(s.warnings()).isEmpty();
  }

  @Test
  void numberStarScale() throws Exception {
    Path f = tmp.resolve("a.sql");
    Files.writeString(f, "CREATE TABLE A (N NUMBER(*,0), M NUMBER(*), K NUMBER(38,*));");
    RawSchema s = new OracleDdlReader().read(f);
    assertThat(column(s, "A", "N")).extracting(RawColumn::precision, RawColumn::scale).containsExactly(null, 0);
    assertThat(column(s, "A", "M")).extracting(RawColumn::precision, RawColumn::scale).containsExactly(null, null);
    assertThat(column(s, "A", "K")).extracting(RawColumn::precision, RawColumn::scale).containsExactly(38, null);
  }

  @Test
  void inlineConstraintsAreRead() throws Exception {
    Path f = tmp.resolve("a.sql");
    Files.writeString(f, """
        CREATE TABLE T1 (ID NUMBER(5) PRIMARY KEY, LIB VARCHAR2(10));
        CREATE TABLE T2 (ID NUMBER(5) NOT NULL, T1_ID NUMBER(5) REFERENCES T1 (ID) ON DELETE CASCADE, "MiXed" VARCHAR2(3));
        """);
    RawSchema s = new OracleDdlReader().read(f);
    assertThat(table(s, "T1").primaryKey()).containsExactly("ID");
    assertThat(column(s, "T2", "MiXed")).isNotNull();
    assertThat(s.foreignKeys()).singleElement().satisfies(fk -> {
      assertThat(fk.fromTable()).isEqualTo("T2");
      assertThat(fk.fromColumns()).containsExactly("T1_ID");
      assertThat(fk.toTable()).isEqualTo("T1");
      assertThat(fk.onDeleteCascade()).isTrue();
    });
  }

  @Test
  void alterTableAddPrimaryKey() throws Exception {
    Path f = tmp.resolve("a.sql");
    Files.writeString(f, "CREATE TABLE T1 (ID NUMBER(5), B NUMBER(2));\nALTER TABLE T1 ADD CONSTRAINT PK_T1 PRIMARY KEY (ID, B);\n");
    assertThat(table(new OracleDdlReader().read(f), "T1").primaryKey()).containsExactly("ID", "B");
  }

  @Test
  void directoryReadsAllSqlFilesSortedByName() throws Exception {
    Files.writeString(tmp.resolve("b.sql"), "CREATE TABLE B (ID NUMBER);");
    Files.writeString(tmp.resolve("a.sql"), "CREATE TABLE A (ID NUMBER);");
    Files.writeString(tmp.resolve("c.txt"), "CREATE TABLE C (ID NUMBER);");
    assertThat(new OracleDdlReader().read(tmp).tables()).extracting(RawTable::name).containsExactly("A", "B");
  }

  @Test
  void unparsableTableIsWarningNotCrash() throws Exception {
    Path f = tmp.resolve("a.sql");
    Files.writeString(f, "CREATE TABLE CASSEE ID NUMBER(5) ??? !!! garbage ,, ;\nCREATE TABLE OK (ID NUMBER(5));\n");
    RawSchema s = new OracleDdlReader().read(f);
    assertThat(s.tables()).extracting(RawTable::name).containsExactly("OK");
    assertThat(s.warnings()).singleElement().satisfies(w -> assertThat(w).contains("CASSEE"));
  }

  @Test
  void splitterHonoursStringsCommentsAndSlash() {
    var parts = DdlStatementSplitter.split("""
        -- un ; commentaire
        COMMENT ON TABLE X IS 'a;b';
        /* bloc ; */ CREATE TABLE "A;B" (ID NUMBER)
        /
        SPOOL out.log
        SELECT 1 FROM DUAL;
        """);
    assertThat(parts).hasSize(3);
    assertThat(parts.get(0)).contains("'a;b'");
    assertThat(parts.get(1)).contains("\"A;B\"");
    assertThat(parts.get(2)).startsWith("SELECT");
  }
}
