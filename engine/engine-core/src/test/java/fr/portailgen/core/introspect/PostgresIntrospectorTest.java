package fr.portailgen.core.introspect;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.ddl.OracleDdlReader;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.raw.RawColumn;
import fr.portailgen.core.raw.RawForeignKey;
import fr.portailgen.core.raw.RawSchema;
import fr.portailgen.core.raw.RawTable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class PostgresIntrospectorTest {

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  static DataSource ds;

  @BeforeAll
  static void setup() throws Exception {
    PGSimpleDataSource d = new PGSimpleDataSource();
    d.setUrl(PG.getJdbcUrl());
    d.setUser(PG.getUsername());
    d.setPassword(PG.getPassword());
    ds = d;
    try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
      s.execute("CREATE TABLE \"PERSONNE\" (\"ID_PERSONNE\" BIGINT PRIMARY KEY,"
          + " \"NOM\" VARCHAR(100) NOT NULL, \"PRENOM\" VARCHAR(100), \"MONTANT\" NUMERIC(10,2),"
          + " \"NOTE\" TEXT, \"CREE\" TIMESTAMP, \"ACTIF\" BOOLEAN)");
      s.execute("CREATE TABLE \"CONTRAT\" (\"NUM_CTR\" BIGINT PRIMARY KEY,"
          + " \"ASSURE_R_PERSONNE\" BIGINT, \"DT_EFF_CTR\" DATE)");
      s.execute("COMMENT ON COLUMN \"CONTRAT\".\"DT_EFF_CTR\" IS 'Date d''effet du contrat'");
      s.execute("COMMENT ON TABLE \"CONTRAT\" IS 'Contrats d''assurance'");
      s.execute("CREATE TABLE \"BENEFICIAIRE\" (\"NUM_CTR\" BIGINT NOT NULL,"
          + " \"ID_PERSONNE\" BIGINT NOT NULL, \"TAUX\" INTEGER,"
          + " PRIMARY KEY (\"NUM_CTR\", \"ID_PERSONNE\"),"
          + " CONSTRAINT \"FK_BEN_CTR\" FOREIGN KEY (\"NUM_CTR\") REFERENCES \"CONTRAT\"(\"NUM_CTR\") ON DELETE CASCADE,"
          + " CONSTRAINT \"FK_BEN_PER\" FOREIGN KEY (\"ID_PERSONNE\") REFERENCES \"PERSONNE\"(\"ID_PERSONNE\"))");
      s.execute("CREATE TABLE \"A_B\" (\"ID\" BIGINT PRIMARY KEY, \"ONLY_UNDERSCORE\" VARCHAR(5))");
      s.execute("CREATE TABLE \"AXB\" (\"ID\" BIGINT PRIMARY KEY, \"ONLY_X\" VARCHAR(5))");
      s.execute("CREATE SCHEMA \"S_1\"");
      s.execute("CREATE SCHEMA \"SX1\"");
      s.execute("CREATE TABLE \"S_1\".\"T1\" (\"C_UNDER\" BIGINT PRIMARY KEY)");
      s.execute("CREATE TABLE \"SX1\".\"T1\" (\"C_X\" BIGINT PRIMARY KEY)");
      s.execute("CREATE VIEW \"V_PERSONNE\" AS SELECT \"ID_PERSONNE\" FROM \"PERSONNE\"");
    }
  }

  private RawSchema read() {
    return new PostgresIntrospector().read(ds, "public");
  }

  private static RawTable table(RawSchema raw, String name) {
    return raw.tables().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
  }

  @Test
  void readsOnlyOrdinaryTablesWithExactNames() {
    assertThat(read().tables()).extracting(RawTable::name)
        .containsExactlyInAnyOrder("PERSONNE", "CONTRAT", "BENEFICIAIRE", "A_B", "AXB");
  }

  @Test
  void readsCompositePrimaryKeyInOrder() {
    assertThat(table(read(), "BENEFICIAIRE").primaryKey()).containsExactly("NUM_CTR", "ID_PERSONNE");
  }

  @Test
  void readsCommentsAndNullability() {
    RawSchema raw = read();
    RawTable contrat = table(raw, "CONTRAT");
    assertThat(contrat.comment()).isEqualTo("Contrats d'assurance");
    RawColumn dt = contrat.columns().stream().filter(c -> c.name().equals("DT_EFF_CTR")).findFirst().orElseThrow();
    assertThat(dt.comment()).isEqualTo("Date d'effet du contrat");
    assertThat(dt.nativeType()).isEqualTo("DATE");
    assertThat(dt.nullable()).isTrue();
    RawColumn nom = table(raw, "PERSONNE").columns().stream().filter(c -> c.name().equals("NOM")).findFirst().orElseThrow();
    assertThat(nom.nullable()).isFalse();
    assertThat(nom.comment()).isNull();
  }

  @Test
  void mapsTypesAndSizes() {
    List<RawColumn> cols = table(read(), "PERSONNE").columns();
    RawColumn id = cols.get(0);
    assertThat(id.nativeType()).isEqualTo("BIGINT");
    assertThat(id.length()).isNull();
    assertThat(id.precision()).isNull();
    RawColumn nom = cols.get(1);
    assertThat(nom.nativeType()).isEqualTo("VARCHAR");
    assertThat(nom.length()).isEqualTo(100);
    RawColumn montant = cols.get(3);
    assertThat(montant.nativeType()).isEqualTo("NUMERIC");
    assertThat(montant.precision()).isEqualTo(10);
    assertThat(montant.scale()).isEqualTo(2);
    RawColumn note = cols.get(4);
    assertThat(note.nativeType()).isEqualTo("TEXT");
    assertThat(note.length()).isNull();
    assertThat(cols.get(5).nativeType()).isEqualTo("TIMESTAMP");
    assertThat(cols.get(6).nativeType()).isEqualTo("BOOLEAN");
  }

  @Test
  void readsForeignKeysWithCascade() {
    List<RawForeignKey> fks = read().foreignKeys();
    assertThat(fks).hasSize(2);
    RawForeignKey ctr = fks.stream().filter(f -> f.constraintName().equals("FK_BEN_CTR")).findFirst().orElseThrow();
    assertThat(ctr.fromTable()).isEqualTo("BENEFICIAIRE");
    assertThat(ctr.fromColumns()).containsExactly("NUM_CTR");
    assertThat(ctr.toTable()).isEqualTo("CONTRAT");
    assertThat(ctr.toColumns()).containsExactly("NUM_CTR");
    assertThat(ctr.onDeleteCascade()).isTrue();
    RawForeignKey per = fks.stream().filter(f -> f.constraintName().equals("FK_BEN_PER")).findFirst().orElseThrow();
    assertThat(per.onDeleteCascade()).isFalse();
  }

  @Test
  void underscoreInTableNameIsNotAWildcard() {
    RawSchema raw = read();
    assertThat(table(raw, "A_B").columns()).extracting(RawColumn::name).containsExactly("ID", "ONLY_UNDERSCORE");
    assertThat(table(raw, "AXB").columns()).extracting(RawColumn::name).containsExactly("ID", "ONLY_X");
  }

  @Test
  void underscoreInSchemaNameIsNotAWildcard() {
    RawSchema raw = new PostgresIntrospector().read(ds, "S_1");
    assertThat(raw.tables()).extracting(RawTable::name).containsExactly("T1");
    assertThat(raw.tables().get(0).columns()).extracting(RawColumn::name).containsExactly("C_UNDER");
  }

  @Test
  void detectsSameLinksAsEquivalentOracleDdl() throws Exception {
    String ddl = """
        CREATE TABLE "PERSONNE" ("ID_PERSONNE" NUMBER(19,0) NOT NULL, "NOM" VARCHAR2(100) NOT NULL,
          "PRENOM" VARCHAR2(100), "MONTANT" NUMBER(10,2), "NOTE" CLOB, "CREE" TIMESTAMP, "ACTIF" NUMBER(1,0),
          PRIMARY KEY ("ID_PERSONNE"));
        CREATE TABLE "CONTRAT" ("NUM_CTR" NUMBER(19,0) NOT NULL, "ASSURE_R_PERSONNE" NUMBER(19,0), "DT_EFF_CTR" DATE,
          PRIMARY KEY ("NUM_CTR"));
        CREATE TABLE "BENEFICIAIRE" ("NUM_CTR" NUMBER(19,0) NOT NULL, "ID_PERSONNE" NUMBER(19,0) NOT NULL,
          "TAUX" NUMBER(9,0), PRIMARY KEY ("NUM_CTR", "ID_PERSONNE"),
          CONSTRAINT "FK_BEN_CTR" FOREIGN KEY ("NUM_CTR") REFERENCES "CONTRAT"("NUM_CTR") ON DELETE CASCADE,
          CONSTRAINT "FK_BEN_PER" FOREIGN KEY ("ID_PERSONNE") REFERENCES "PERSONNE"("ID_PERSONNE"));
        """;
    Path f = Files.createTempFile("equiv", ".sql");
    Files.writeString(f, ddl);
    RawSchema oracle = new OracleDdlReader().read(f);

    var pg = new Detector().detect(read(), "pg").model().links();
    var or = new Detector().detect(oracle, "oracle").model().links();
    assertThat(pg).isNotEmpty();
    assertThat(summary(pg)).containsExactlyInAnyOrderElementsOf(summary(or));
  }

  private static List<String> summary(List<MetaLink> links) {
    return links.stream().map(l -> l.id() + ":" + l.kind()).collect(Collectors.toList());
  }
}
