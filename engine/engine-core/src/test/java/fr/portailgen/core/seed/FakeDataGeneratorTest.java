package fr.portailgen.core.seed;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.ddl.OracleDdlReader;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaSeedHints;
import fr.portailgen.core.model.MetaSeedHints.ColumnFake;
import fr.portailgen.core.model.MetaSeedHints.TableSeed;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.SqlType;
import fr.portailgen.core.overrides.Overrides;
import fr.portailgen.core.overrides.OverridesMerger;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class FakeDataGeneratorTest {

  @Container static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16");

  static DataSource ds;

  @BeforeAll
  static void setup() {
    PGSimpleDataSource d = new PGSimpleDataSource();
    d.setUrl(PG.getJdbcUrl());
    d.setUser(PG.getUsername());
    d.setPassword(PG.getPassword());
    ds = d;
  }

  static String fingerprint(MetaModel m) throws Exception {
    StringBuilder all = new StringBuilder();
    try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
      for (MetaTable t : m.tables()) {
        try (ResultSet rs = s.executeQuery("SELECT md5(coalesce(string_agg(x::text, ';' ORDER BY x::text), ''))"
            + " FROM " + DemoSchemaWriter.q(t.name()) + " x")) {
          rs.next();
          all.append(t.name()).append('=').append(rs.getString(1)).append(';');
        }
      }
    }
    return all.toString();
  }

  /**
   * La démo actuelle (source non MCD) doit produire exactement les mêmes données qu'avant le lot 3 (R1).
   * Empreinte relevée sur le générateur avant les modifications du lot 3.
   */
  @Test
  void demoInchangee() throws Exception {
    Path root = Path.of("../../clients/demo");
    MetaModel m = new OverridesMerger().merge(
        new Detector().detect(new OracleDdlReader().read(root.resolve("ddl/historique_assurance_vie.sql")), "demo"),
        Overrides.read(root.resolve("overrides.json"))).model();
    new DemoSchemaWriter().recreate(ds, m);
    new FakeDataGenerator().fill(ds, m, 300, 42L);
    assertThat(fingerprint(m)).isEqualTo("PERSONNE=97c4893c88136ff0f3924de7a3344d58;CONTRAT=8ce83915a15a275ede688c30991643ac;"
        + "BENEFICIAIRE=c9b5383525bcc9819198be664707351a;VERSEMENT=c7ede5680a0b3c736cb89761d5f0cf87;"
        + "ADRESSE=8f98959d401580d77d5755ff33f99dae;JOURNAL_EDITION=ad4edccb7553c0ccbf4486ecce787375;");
  }

  // ---------------------------------------------------------------- outils (modèles MCD construits à la main)

  static MetaColumn col(String name, SqlType type, boolean nullable) {
    return switch (type) {
      case INTEGER -> new MetaColumn(name, name, type, "NUMBER", null, 18, 0, nullable, false);
      case DECIMAL -> new MetaColumn(name, name, type, "NUMBER", null, 18, 2, nullable, false);
      case DATE -> new MetaColumn(name, name, type, "DATE", null, null, null, nullable, false);
      default -> new MetaColumn(name, name, type, "VARCHAR2", 50, null, null, nullable, false);
    };
  }

  static MetaTable table(String name, List<MetaColumn> cols, List<String> pk, List<String> display,
      List<String> search) {
    return new MetaTable(name, name, cols, pk, display, display, search, null);
  }

  static MetaTable idTable(String name, String id) {
    return table(name, List.of(col(id, SqlType.INTEGER, false)), List.of(id), List.of(), List.of());
  }

  static MetaLink link(String from, String col, String to, String toCol) {
    return new MetaLink(MetaLink.idOf(from, List.of(col), to), from, List.of(col), to, List.of(toCol),
        LinkKind.REFERENCE, LinkSource.NAMING_CONVENTION, 0.9);
  }

  static MetaModel mcd(List<MetaTable> tables, List<MetaLink> links, String central,
      Map<String, TableSeed> hints) {
    return new MetaModel("mcd:test.mcd", tables, links, central, List.of(), new MetaSeedHints(hints));
  }

  static void seed(MetaModel m, int rows) {
    new DemoSchemaWriter().recreate(ds, m);
    new FakeDataGenerator().fill(ds, m, rows, 42L);
  }

  static long count(String sql) throws Exception {
    try (Connection c = ds.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
      rs.next();
      return rs.getLong(1);
    }
  }

  /** Comme {@link #count(String)}, avec « aujourd'hui » (paramètre ?) côté Java : le conteneur est en UTC. */
  static long countToday(String sql) throws Exception {
    try (Connection c = ds.getConnection(); java.sql.PreparedStatement s = c.prepareStatement(sql)) {
      s.setDate(1, java.sql.Date.valueOf(LocalDate.now()));
      try (ResultSet rs = s.executeQuery()) {
        rs.next();
        return rs.getLong(1);
      }
    }
  }

  static List<String> strings(String sql) throws Exception {
    List<String> out = new ArrayList<>();
    try (Connection c = ds.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
      while (rs.next()) {
        out.add(rs.getString(1));
      }
    }
    return out;
  }

  // ---------------------------------------------------------------- indications fake

  @Test
  void fakeNomPrenom() throws Exception {
    MetaTable per = table("PERNP", List.of(col("PER_NID", SqlType.INTEGER, false),
        col("PER_VNOM", SqlType.STRING, true), col("PER_VPRN", SqlType.STRING, true)),
        List.of("PER_NID"), List.of(), List.of());
    seed(mcd(List.of(per), List.of(), "PERNP", Map.of("PERNP", new TableSeed(null, null, Map.of(
        "PER_VNOM", new ColumnFake("nom", null), "PER_VPRN", new ColumnFake("prenom", null))))), 500);
    assertThat(count("SELECT count(*) FROM \"PERNP\"")).isEqualTo(500);
    assertThat(count("SELECT count(*) FROM \"PERNP\" WHERE \"PER_VNOM\" IS NULL OR \"PER_VPRN\" IS NULL"))
        .isZero();
    assertThat(strings("SELECT \"PER_VNOM\" FROM \"PERNP\"")).isSubsetOf(FakeValues.NOMS);
    assertThat(strings("SELECT \"PER_VPRN\" FROM \"PERNP\"")).isSubsetOf(FakeValues.PRENOMS);
  }

  @Test
  void colonnesAffichageJamaisVides() throws Exception {
    MetaTable t = table("AFF", List.of(col("AFF_NID", SqlType.INTEGER, false),
        col("AFF_VLIB", SqlType.STRING, true), col("AFF_VREF", SqlType.STRING, true),
        col("AFF_VAUT", SqlType.STRING, true)), List.of("AFF_NID"), List.of("AFF_VLIB"), List.of("AFF_VREF"));
    seed(mcd(List.of(t), List.of(), "AFF", Map.of()), 500);
    assertThat(count("SELECT count(*) FROM \"AFF\" WHERE \"AFF_VLIB\" IS NULL OR \"AFF_VREF\" IS NULL"))
        .isZero();
    // les autres colonnes nullables gardent des valeurs vides
    assertThat(count("SELECT count(*) FROM \"AFF\" WHERE \"AFF_VAUT\" IS NULL")).isPositive();
  }

  @Test
  void fakeCodeValues() throws Exception {
    MetaTable t = table("CODES", List.of(col("COD_NID", SqlType.INTEGER, false),
        col("COD_CAPP", SqlType.STRING, true), col("COD_CLIB", SqlType.STRING, true),
        col("COD_CVID", SqlType.STRING, true)), List.of("COD_NID"), List.of(), List.of());
    seed(mcd(List.of(t), List.of(), "CODES", Map.of("CODES", new TableSeed(null, null, Map.of(
        "COD_CAPP", new ColumnFake("code", List.of("ARB", "STI")),
        "COD_CLIB", new ColumnFake("code", null),
        "COD_CVID", new ColumnFake("code", List.of()))))), 300);
    List<String> apps = strings("SELECT \"COD_CAPP\" FROM \"CODES\"");
    assertThat(apps).hasSize(300).doesNotContainNull().isSubsetOf("ARB", "STI").contains("ARB", "STI");
    assertThat(strings("SELECT \"COD_CLIB\" FROM \"CODES\" UNION ALL SELECT \"COD_CVID\" FROM \"CODES\""))
        .hasSize(600).allMatch(v -> v != null && v.matches("[A-Z0-9]{3,4}"));
  }

  @Test
  void fakesDivers() throws Exception {
    MetaTable t = table("DIV", List.of(col("DIV_NID", SqlType.INTEGER, false),
        col("DIV_VCP", SqlType.STRING, true), col("DIV_VTEL", SqlType.STRING, true),
        col("DIV_VMEL", SqlType.STRING, true), col("DIV_VIBA", SqlType.STRING, true),
        col("DIV_FMNT", SqlType.DECIMAL, true), col("DIV_DNAI", SqlType.DATE, true),
        col("DIV_DPAS", SqlType.DATE, true), col("DIV_VVIL", SqlType.STRING, true),
        col("DIV_VADR", SqlType.STRING, true)),
        List.of("DIV_NID"), List.of(), List.of());
    seed(mcd(List.of(t), List.of(), "DIV", Map.of("DIV", new TableSeed(null, null, Map.of(
        "DIV_VCP", new ColumnFake("codePostal", null), "DIV_VTEL", new ColumnFake("telephone", null),
        "DIV_VMEL", new ColumnFake("email", null), "DIV_VIBA", new ColumnFake("iban", null),
        "DIV_FMNT", new ColumnFake("montant", null), "DIV_DNAI", new ColumnFake("dateNaissance", null),
        "DIV_DPAS", new ColumnFake("datePassee", null), "DIV_VVIL", new ColumnFake("ville", null),
        "DIV_VADR", new ColumnFake("adresse", null))))), 300);
    assertThat(strings("SELECT \"DIV_VCP\" FROM \"DIV\"")).allMatch(v -> v != null && v.matches("\\d{5}"));
    assertThat(strings("SELECT \"DIV_VTEL\" FROM \"DIV\""))
        .allMatch(v -> v != null && v.matches("0\\d \\d{2} \\d{2} \\d{2} \\d{2}"));
    assertThat(strings("SELECT \"DIV_VMEL\" FROM \"DIV\""))
        .allMatch(v -> v != null && v.matches("[a-z-]+\\.[a-z-]+@exemple\\.fr"));
    assertThat(strings("SELECT \"DIV_VIBA\" FROM \"DIV\"")).allMatch(v -> v != null && v.matches("FR76\\d{23}"));
    assertThat(strings("SELECT \"DIV_VVIL\" FROM \"DIV\"")).isSubsetOf(FakeValues.VILLES);
    assertThat(count("SELECT count(*) FROM \"DIV\" WHERE \"DIV_VADR\" IS NULL")).isZero();
    assertThat(count("SELECT count(*) FROM \"DIV\" WHERE \"DIV_FMNT\" IS NULL OR \"DIV_FMNT\" <= 0"
        + " OR \"DIV_FMNT\" <> round(\"DIV_FMNT\", 2)")).isZero();
    assertThat(count("SELECT count(*) FROM \"DIV\" WHERE \"DIV_DNAI\" IS NULL"
        + " OR \"DIV_DNAI\" NOT BETWEEN DATE '1930-01-01' AND DATE '2000-12-31'")).isZero();
    assertThat(countToday("SELECT count(*) FROM \"DIV\" WHERE \"DIV_DPAS\" IS NULL"
        + " OR \"DIV_DPAS\" NOT BETWEEN DATE '1990-01-01' AND ?")).isZero();
  }

  /** Review Focus 4 : une indication incompatible (modèle construit à la main) est ignorée sans erreur. */
  @Test
  void fakeIncompatibleIgnore() throws Exception {
    MetaTable t = table("INCOMP", List.of(col("INC_NID", SqlType.INTEGER, false),
        col("INC_DDEB", SqlType.DATE, true)), List.of("INC_NID"), List.of(), List.of());
    seed(mcd(List.of(t), List.of(), "INCOMP", Map.of("INCOMP", new TableSeed(null, null, Map.of(
        "INC_DDEB", new ColumnFake("nom", null), "ABSENTE", new ColumnFake("nom", null))))), 100);
    assertThat(count("SELECT count(*) FROM \"INCOMP\"")).isEqualTo(100);
    assertThat(count("SELECT count(*) FROM \"INCOMP\" WHERE \"INC_DDEB\" IS NOT NULL")).isPositive();
    assertThat(countToday("SELECT count(*) FROM \"INCOMP\" WHERE \"INC_DDEB\" NOT BETWEEN DATE '1990-01-01'"
        + " AND ?")).isZero();
  }

  // ---------------------------------------------------------------- parent principal, minimum, héritage

  @Test
  void mainParentEtMinimum() throws Exception {
    MetaTable v = table("MV", List.of(col("MV_NID", SqlType.INTEGER, false),
        col("V_R_A", SqlType.INTEGER, false), col("V_R_P", SqlType.INTEGER, false)),
        List.of("MV_NID"), List.of(), List.of());
    MetaModel m = mcd(List.of(idTable("MA", "MA_NID"), idTable("MP", "MP_NID"), v),
        List.of(link("MV", "V_R_A", "MA", "MA_NID"), link("MV", "V_R_P", "MP", "MP_NID")), "MP",
        Map.of("MV", new TableSeed("V_R_P", 1, Map.of())));
    seed(m, 300);
    assertThat(count("SELECT count(*) FROM \"MP\"")).isEqualTo(300);
    assertThat(count("SELECT count(*) FROM \"MP\" p WHERE NOT EXISTS"
        + " (SELECT 1 FROM \"MV\" v WHERE v.\"V_R_P\" = p.\"MP_NID\")")).isZero();
    // au plus max(n, 5) lignes par parent
    assertThat(count("SELECT coalesce(max(n), 0) FROM (SELECT count(*) n FROM \"MV\" GROUP BY \"V_R_P\") x"))
        .isLessThanOrEqualTo(5);
  }

  @Test
  void minimumSuperieurAuMaximumParDefaut() throws Exception {
    MetaTable v = table("NV", List.of(col("NV_NID", SqlType.INTEGER, false),
        col("V_R_NP", SqlType.INTEGER, false)), List.of("NV_NID"), List.of(), List.of());
    seed(mcd(List.of(idTable("NP", "NP_NID"), v), List.of(link("NV", "V_R_NP", "NP", "NP_NID")), "NP",
        Map.of("NV", new TableSeed(null, 7, Map.of()))), 50);
    assertThat(count("SELECT count(*) FROM (SELECT count(*) n FROM \"NV\" GROUP BY \"V_R_NP\") x"
        + " WHERE n <> 7")).isZero();
    assertThat(count("SELECT count(DISTINCT \"V_R_NP\") FROM \"NV\"")).isEqualTo(50);
  }

  /** R2 : clé primaire = colonne du lien principal (héritage 1-1) : une ligne au plus, une exactement si min ≥ 1. */
  @Test
  void heritageUnPourUn() throws Exception {
    MetaTable h = table("HF", List.of(col("HF_R_HP", SqlType.INTEGER, false),
        col("HF_VLIB", SqlType.STRING, true)), List.of("HF_R_HP"), List.of(), List.of());
    MetaTable g = idTable("HG", "HG_R_HP");
    seed(mcd(List.of(idTable("HP", "HP_NID"), h, g),
        List.of(link("HF", "HF_R_HP", "HP", "HP_NID"), link("HG", "HG_R_HP", "HP", "HP_NID")),
        "HP", Map.of("HF", new TableSeed("HF_R_HP", 1, Map.of()))), 200);
    assertThat(count("SELECT count(*) FROM \"HF\"")).isEqualTo(200);
    assertThat(count("SELECT count(*) FROM \"HP\" p WHERE NOT EXISTS"
        + " (SELECT 1 FROM \"HF\" h WHERE h.\"HF_R_HP\" = p.\"HP_NID\")")).isZero();
    // sans minimum : au plus une ligne par parent, et pas toujours une
    assertThat(count("SELECT count(*) FROM \"HG\"")).isBetween(1L, 199L);
  }

  // ---------------------------------------------------------------- plausibilité sans indication

  @Test
  void plausibiliteParDefaut() throws Exception {
    MetaTable t = table("PLAU", List.of(col("PLA_NID", SqlType.INTEGER, false),
        col("PLA_DDEB", SqlType.DATE, true), col("PLA_DFIN", SqlType.DATE, false),
        col("PLA_FMNT", SqlType.DECIMAL, true), col("PLA_FTAUX", SqlType.DECIMAL, false),
        col("PLA_EACT", SqlType.INTEGER, true), col("PLAREVAL", SqlType.INTEGER, false),
        col("PLA_NQTE", SqlType.INTEGER, false)),
        List.of("PLA_NID"), List.of(), List.of());
    seed(mcd(List.of(t), List.of(), "PLAU", Map.of()), 500);
    String today = LocalDate.now().toString();
    for (String d : List.of("PLA_DDEB", "PLA_DFIN")) {
      assertThat(count("SELECT count(*) FROM \"PLAU\" WHERE \"" + d + "\" NOT BETWEEN DATE '1990-01-01'"
          + " AND DATE '" + today + "'")).as(d).isZero();
      assertThat(count("SELECT count(*) FROM \"PLAU\" WHERE \"" + d + "\" < DATE '2000-01-01'")).as(d)
          .isPositive();
    }
    for (String f : List.of("PLA_FMNT", "PLA_FTAUX")) {
      assertThat(count("SELECT count(*) FROM \"PLAU\" WHERE \"" + f + "\" < 0"
          + " OR \"" + f + "\" <> round(\"" + f + "\", 2) OR \"" + f + "\" > 1000000")).as(f).isZero();
    }
    for (String e : List.of("PLA_EACT", "PLAREVAL")) {
      assertThat(count("SELECT count(*) FROM \"PLAU\" WHERE \"" + e + "\" NOT IN (0, 1)")).as(e).isZero();
      assertThat(count("SELECT count(DISTINCT \"" + e + "\") FROM \"PLAU\"")).as(e).isEqualTo(2);
    }
    assertThat(count("SELECT count(*) FROM \"PLAU\" WHERE \"PLA_NQTE\" > 1")).isPositive();
  }

  /** Lettre C (code) sans indication, modèle MCD : code court lisible plutôt qu'une phrase. */
  @Test
  void codesParDefautMcd() throws Exception {
    MetaTable t = table("CPD", List.of(col("CPD_NID", SqlType.INTEGER, false),
        col("CPD_CTYP", SqlType.STRING, false), col("CPDRCCOD", SqlType.STRING, true)),
        List.of("CPD_NID"), List.of(), List.of());
    seed(mcd(List.of(t), List.of(), "CPD", Map.of()), 300);
    assertThat(strings("SELECT \"CPD_CTYP\" FROM \"CPD\" UNION ALL SELECT \"CPDRCCOD\" FROM \"CPD\""
        + " WHERE \"CPDRCCOD\" IS NOT NULL")).hasSizeGreaterThan(500)
        .allMatch(v -> v.matches("[A-Z0-9]{3,4}"));
  }

  @Test
  void fakeDateFinMinoritaireApresDebut() throws Exception {
    MetaTable t = table("DFN", List.of(col("DFN_NID", SqlType.INTEGER, false),
        col("DFN_DFIN", SqlType.DATE, true), col("DFN_DNAI", SqlType.DATE, true),
        col("DFN_DSEUL", SqlType.DATE, true)),
        List.of("DFN_NID"), List.of(), List.of());
    seed(mcd(List.of(t), List.of(), "DFN", Map.of("DFN", new TableSeed(null, null, Map.of(
        "DFN_DNAI", new ColumnFake("dateNaissance", null),
        "DFN_DFIN", new ColumnFake("dateFin", List.of("DFN_DNAI")),
        "DFN_DSEUL", new ColumnFake("dateFin", null))))), 2000);
    for (String d : List.of("DFN_DFIN", "DFN_DSEUL")) {
      assertThat(count("SELECT count(*) FROM \"DFN\" WHERE \"" + d + "\" IS NOT NULL")).as(d)
          .isBetween(100L, 350L);
      assertThat(countToday("SELECT count(*) FROM \"DFN\" WHERE \"" + d + "\" > ?")).as(d).isZero();
    }
    // sans colonne de début : après le 1er janvier 1990
    assertThat(count("SELECT count(*) FROM \"DFN\" WHERE \"DFN_DSEUL\" <= DATE '1990-01-01'")).isZero();
    // la colonne de début est déclarée après la colonne de fin : la fin reste postérieure
    assertThat(count("SELECT count(*) FROM \"DFN\" WHERE \"DFN_DFIN\" <= \"DFN_DNAI\"")).isZero();
    // dans la seconde moitié de l'intervalle début → aujourd'hui
    assertThat(countToday("SELECT count(*) FROM \"DFN\" WHERE \"DFN_DFIN\" - \"DFN_DNAI\" < (? - \"DFN_DNAI\") / 2"))
        .isZero();
  }
}
