package fr.portailgen.core.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.portailgen.core.ddl.OracleDdlReader;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.SqlType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class SeedTest {

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  static final String DDL = """
      CREATE TABLE PERSONNE (
        ID_PERSONNE NUMBER(10) PRIMARY KEY,
        NOM VARCHAR2(100) NOT NULL,
        PRENOM VARCHAR2(100),
        DT_NAISS DATE,
        DT_DECES DATE,
        ADR_LIGNE1 VARCHAR2(200),
        CP VARCHAR2(5),
        VILLE VARCHAR2(80),
        CONJOINT_R_PERSONNE NUMBER(10)
      );
      COMMENT ON TABLE PERSONNE IS 'Personnes physiques';
      CREATE TABLE CONTRAT (
        NUM_CTR VARCHAR2(12) PRIMARY KEY,
        ASSURE_R_PERSONNE NUMBER(10) NOT NULL,
        MT_PRIME NUMBER(12,2),
        DT_EFFET DATE
      );
      CREATE TABLE BENEFICIAIRE (
        NUM_CTR VARCHAR2(12) NOT NULL,
        NUM_ORDRE NUMBER(3) NOT NULL,
        BENEF_R_PERSONNE NUMBER(10),
        TAUX NUMBER(5,2),
        CONSTRAINT PK_BENEF PRIMARY KEY (NUM_CTR, NUM_ORDRE),
        CONSTRAINT FK_BENEF_CTR FOREIGN KEY (NUM_CTR) REFERENCES CONTRAT (NUM_CTR) ON DELETE CASCADE
      );
      CREATE TABLE VERSEMENT (
        ID_VERSEMENT NUMBER(10) PRIMARY KEY,
        NUM_CTR VARCHAR2(12) NOT NULL,
        MT_VERSEMENT NUMBER(12,2),
        DT_VERSEMENT DATE,
        CONSTRAINT FK_VERS_CTR FOREIGN KEY (NUM_CTR) REFERENCES CONTRAT (NUM_CTR)
      );
      """;

  static DataSource ds;
  static MetaModel model;

  @TempDir static Path tmp;

  @BeforeAll
  static void setup() throws Exception {
    PGSimpleDataSource d = new PGSimpleDataSource();
    d.setUrl(PG.getJdbcUrl());
    d.setUser(PG.getUsername());
    d.setPassword(PG.getPassword());
    ds = d;
    Path f = tmp.resolve("demo.sql");
    Files.writeString(f, DDL);
    model = new Detector().detect(new OracleDdlReader().read(f), "demo").model();
    new DemoSchemaWriter().recreate(ds, model);
    new FakeDataGenerator().fill(ds, model, 200, 42L);
  }

  static long count(String sql) throws Exception {
    try (Connection c = ds.getConnection(); Statement s = c.createStatement();
        ResultSet rs = s.executeQuery(sql)) {
      rs.next();
      return rs.getLong(1);
    }
  }

  static String fingerprint() throws Exception {
    try (Connection c = ds.getConnection(); Statement s = c.createStatement();
        ResultSet rs = s.executeQuery("SELECT md5(string_agg(\"ID_PERSONNE\" || '|' || coalesce(\"NOM\",'') || '|'"
            + " || coalesce(\"PRENOM\",'') || '|' || coalesce(\"DT_NAISS\"::text,'') || '|'"
            + " || coalesce(\"VILLE\",'') || '|' || coalesce(\"CONJOINT_R_PERSONNE\"::text,''), ';'"
            + " ORDER BY \"ID_PERSONNE\")) FROM \"PERSONNE\"")) {
      rs.next();
      return rs.getString(1);
    }
  }

  @Test
  void createsSchemaAndRespectsLinks() throws Exception {
    assertThat(count("SELECT count(*) FROM \"PERSONNE\"")).isEqualTo(200);
    assertThat(count("SELECT count(*) FROM \"CONTRAT\"")).isPositive();
    assertThat(count("SELECT count(*) FROM \"BENEFICIAIRE\"")).isPositive();
    assertThat(count("SELECT count(*) FROM \"VERSEMENT\"")).isPositive();
    assertThat(count("SELECT count(*) FROM \"BENEFICIAIRE\" b WHERE NOT EXISTS"
        + " (SELECT 1 FROM \"CONTRAT\" c WHERE c.\"NUM_CTR\" = b.\"NUM_CTR\")")).isZero();
    // seules les FK déclarées deviennent des contraintes
    assertThat(count("SELECT count(*) FROM information_schema.table_constraints"
        + " WHERE constraint_type = 'FOREIGN KEY' AND table_schema = 'public'")).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM \"PERSONNE\" WHERE \"DT_DECES\" IS NOT NULL"
        + " AND \"DT_DECES\" <= \"DT_NAISS\"")).isZero();
    assertThat(count("SELECT count(*) FROM \"PERSONNE\" WHERE \"DT_NAISS\" NOT BETWEEN"
        + " DATE '1920-01-01' AND DATE '1990-12-31'")).isZero();
    assertThat(count("SELECT count(*) FROM \"PERSONNE\" WHERE \"DT_DECES\" IS NOT NULL")).isPositive();
  }

  @Test
  void handlesSelfReferenceCycle() throws Exception {
    long linked = count("SELECT count(*) FROM \"PERSONNE\" WHERE \"CONJOINT_R_PERSONNE\" IS NOT NULL");
    assertThat(linked).isBetween(20L, 120L);
    assertThat(count("SELECT count(*) FROM \"PERSONNE\" p WHERE \"CONJOINT_R_PERSONNE\" IS NOT NULL"
        + " AND NOT EXISTS (SELECT 1 FROM \"PERSONNE\" q WHERE q.\"ID_PERSONNE\" = p.\"CONJOINT_R_PERSONNE\")"))
        .isZero();
    assertThat(count("SELECT count(*) FROM \"PERSONNE\" WHERE \"CONJOINT_R_PERSONNE\" = \"ID_PERSONNE\"")).isZero();
  }

  @Test
  void deterministic() throws Exception {
    String first = fingerprint();
    new DemoSchemaWriter().recreate(ds, model);
    new FakeDataGenerator().fill(ds, model, 200, 42L);
    assertThat(fingerprint()).isEqualTo(first);
    new DemoSchemaWriter().recreate(ds, model);
    new FakeDataGenerator().fill(ds, model, 200, 43L);
    assertThat(fingerprint()).isNotEqualTo(first);
    new DemoSchemaWriter().recreate(ds, model);
    new FakeDataGenerator().fill(ds, model, 200, 42L);
  }

  @Test
  void conventionLinksHaveFewOrphans() throws Exception {
    long total = count("SELECT count(*) FROM \"CONTRAT\"");
    long orphans = count("SELECT count(*) FROM \"CONTRAT\" c WHERE NOT EXISTS"
        + " (SELECT 1 FROM \"PERSONNE\" p WHERE p.\"ID_PERSONNE\" = c.\"ASSURE_R_PERSONNE\")");
    assertThat(orphans).isPositive();
    assertThat(orphans * 100.0 / total).isLessThanOrEqualTo(5.0);
  }

  @Test
  void unbreakableCycleIsRejected() {
    MetaColumn id = new MetaColumn("ID", "Id", SqlType.INTEGER, "NUMBER", null, 10, 0, false, false);
    MetaColumn ref = new MetaColumn("REF", "Ref", SqlType.INTEGER, "NUMBER", null, 10, 0, false, false);
    MetaTable a = new MetaTable("A", "A", List.of(id, ref), List.of("ID"), List.of());
    MetaTable b = new MetaTable("B", "B", List.of(id, ref), List.of("ID"), List.of());
    MetaModel m = new MetaModel("x", List.of(a, b), List.of(
        new MetaLink("A(REF)->B", "A", List.of("REF"), "B", List.of("ID"), LinkKind.REFERENCE,
            LinkSource.NAMING_CONVENTION, 0.9),
        new MetaLink("B(REF)->A", "B", List.of("REF"), "A", List.of("ID"), LinkKind.REFERENCE,
            LinkSource.NAMING_CONVENTION, 0.9)), "A");
    assertThatThrownBy(() -> new FakeDataGenerator().fill(ds, m, 10, 1L))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("A").hasMessageContaining("B");
  }

  static void exec(String... sqls) throws Exception {
    try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
      for (String q : sqls) {
        st.execute(q);
      }
    }
  }

  static MetaModel modelOf(String ddl) throws Exception {
    Path f = Files.createTempFile(tmp, "ddl", ".sql");
    Files.writeString(f, ddl);
    return new Detector().detect(new OracleDdlReader().read(f), "demo").model();
  }

  @Test
  void cascadeCompositionSurvivesRoundTrip() throws Exception {
    MetaModel m = modelOf("""
        CREATE TABLE DOC (ID_DOC NUMBER(10) PRIMARY KEY, LIB VARCHAR2(50));
        CREATE TABLE LIGNE_DOC (ID_LIGNE NUMBER(10) PRIMARY KEY, ID_DOC NUMBER(10) NOT NULL,
          CONSTRAINT FK_LD FOREIGN KEY (ID_DOC) REFERENCES DOC (ID_DOC) ON DELETE CASCADE);
        CREATE TABLE PIECE (ID_PIECE NUMBER(10) PRIMARY KEY, ID_DOC NUMBER(10) NOT NULL,
          CONSTRAINT FK_PC FOREIGN KEY (ID_DOC) REFERENCES DOC (ID_DOC));
        """);
    assertThat(m.links()).filteredOn(l -> l.fromTable().equals("LIGNE_DOC"))
        .extracting(MetaLink::kind).containsExactly(LinkKind.COMPOSITION);
    try {
      assertThat(new DemoSchemaWriter().recreate(ds, m)).isEmpty();
      new FakeDataGenerator().fill(ds, m, 20, 7L);
      assertThat(count("SELECT count(*) FROM information_schema.referential_constraints rc"
          + " JOIN information_schema.table_constraints tc ON tc.constraint_name = rc.constraint_name"
          + " WHERE tc.table_name = 'LIGNE_DOC' AND rc.delete_rule = 'CASCADE'")).isEqualTo(1);
      assertThat(count("SELECT count(*) FROM information_schema.referential_constraints rc"
          + " JOIN information_schema.table_constraints tc ON tc.constraint_name = rc.constraint_name"
          + " WHERE tc.table_name = 'PIECE' AND rc.delete_rule = 'NO ACTION'")).isEqualTo(1);
      MetaModel back = new Detector().detect(new fr.portailgen.core.introspect.PostgresIntrospector()
          .read(ds, "public"), "demo").model();
      java.util.function.Function<MetaModel, java.util.Map<String, LinkKind>> kinds = x -> x.links().stream()
          .filter(l -> l.fromTable().equals("LIGNE_DOC") || l.fromTable().equals("PIECE"))
          .collect(java.util.stream.Collectors.toMap(MetaLink::id, MetaLink::kind));
      assertThat(kinds.apply(back)).isEqualTo(kinds.apply(m)).hasSize(2);
    } finally {
      exec("DROP TABLE IF EXISTS \"LIGNE_DOC\", \"PIECE\", \"DOC\" CASCADE");
    }
  }

  private static MetaColumn intCol(String n) {
    return new MetaColumn(n, n, SqlType.INTEGER, "NUMBER", null, 10, 0, false, false);
  }

  @Test
  void declaredFkWithReorderedTargetColumnsKeepsPairing() throws Exception {
    MetaTable p = new MetaTable("T_P", "P", List.of(intCol("A"), intCol("B")), List.of("A", "B"), List.of());
    MetaTable c = new MetaTable("T_C", "C", List.of(intCol("ID"), intCol("X"), intCol("Y")), List.of("ID"),
        List.of());
    MetaModel m = new MetaModel("x", List.of(p, c), List.of(
        new MetaLink("T_C(Y,X)->T_P", "T_C", List.of("Y", "X"), "T_P", List.of("B", "A"), LinkKind.REFERENCE,
            LinkSource.DECLARED_FK, 1.0)), "T_P");
    try {
      assertThat(new DemoSchemaWriter().recreate(ds, m)).isEmpty();
      exec("INSERT INTO \"T_P\" VALUES (1, 2)", "INSERT INTO \"T_C\" VALUES (1, 1, 2)");
      assertThatThrownBy(() -> exec("INSERT INTO \"T_C\" VALUES (2, 2, 1)"))
          .hasMessageContaining("foreign key");
    } finally {
      exec("DROP TABLE IF EXISTS \"T_C\", \"T_P\" CASCADE");
    }
  }

  @Test
  void declaredFkToNonPrimaryKeyIsSkippedWithWarning() throws Exception {
    MetaTable p = new MetaTable("T_P", "P", List.of(intCol("A"), intCol("B")), List.of("A"), List.of());
    MetaTable c = new MetaTable("T_C", "C", List.of(intCol("ID"), intCol("X")), List.of("ID"), List.of());
    MetaModel m = new MetaModel("x", List.of(p, c), List.of(
        new MetaLink("T_C(X)->T_P", "T_C", List.of("X"), "T_P", List.of("B"), LinkKind.REFERENCE,
            LinkSource.DECLARED_FK, 1.0)), "T_P");
    try {
      assertThat(new DemoSchemaWriter().recreate(ds, m)).singleElement().asString().contains("T_C(X)->T_P");
      assertThat(count("SELECT count(*) FROM information_schema.table_constraints"
          + " WHERE constraint_type = 'FOREIGN KEY' AND table_name = 'T_C'")).isZero();
    } finally {
      exec("DROP TABLE IF EXISTS \"T_C\", \"T_P\" CASCADE");
    }
  }

  private static DataSource freshDb(String name) throws Exception {
    exec("DROP DATABASE IF EXISTS " + name, "CREATE DATABASE " + name);
    PGSimpleDataSource d = new PGSimpleDataSource();
    d.setUrl(PG.getJdbcUrl().replace("/" + PG.getDatabaseName(), "/" + name));
    d.setUser(PG.getUsername());
    d.setPassword(PG.getPassword());
    return d;
  }

  private static long countIn(DataSource d, String sql) throws Exception {
    try (Connection c = d.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
      rs.next();
      return rs.getLong(1);
    }
  }

  @Test
  void refusesToTouchExistingTablesWithoutMarker() throws Exception {
    DataSource other = freshDb("clientdb");
    try (Connection c = other.getConnection(); Statement s = c.createStatement()) {
      s.execute("CREATE TABLE \"PERSONNE\" (\"ID_PERSONNE\" bigint PRIMARY KEY, \"NOM\" text)");
      s.execute("INSERT INTO \"PERSONNE\" VALUES (1, 'precieux')");
    }
    assertThatThrownBy(() -> new DemoSchemaWriter().recreate(other, model))
        .isInstanceOf(DemoSchemaWriter.NotADemoDatabaseException.class)
        .hasMessageContaining("PERSONNE").hasMessageContaining("--force");
    assertThat(countIn(other, "SELECT count(*) FROM \"PERSONNE\"")).isEqualTo(1);
    // --force : autorisé
    new DemoSchemaWriter().recreate(other, model, true);
    assertThat(countIn(other, "SELECT count(*) FROM \"PERSONNE\"")).isZero();
  }

  @Test
  void acceptsFreshDatabaseThenReseedWithMarker() throws Exception {
    DataSource fresh = freshDb("freshdb");
    new DemoSchemaWriter().recreate(fresh, model);
    assertThat(countIn(fresh, "SELECT count(*) FROM information_schema.tables WHERE table_name = 'portailgen_demo'"))
        .isEqualTo(1);
    new DemoSchemaWriter().recreate(fresh, model);
  }
}
