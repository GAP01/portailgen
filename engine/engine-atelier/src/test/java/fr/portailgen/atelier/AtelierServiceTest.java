package fr.portailgen.atelier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fr.portailgen.atelier.AtelierService.ColumnView;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.overrides.Correction;
import fr.portailgen.core.overrides.Overrides;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

/** Service de l'atelier sans base : l'analyse d'un DDL et les corrections n'ouvrent aucune connexion. */
class AtelierServiceTest {

  private static final AtelierSource DDL = new AtelierSource("ddl", "ddl/atelier.sql", null, null, null);

  @TempDir Path root;
  Path project;
  JdbcTemplate jdbc;
  ExecutorService executor = Executors.newSingleThreadExecutor();

  @BeforeEach
  void prepare() throws Exception {
    Path ddl = root.resolve("ddl/atelier.sql");
    Files.createDirectories(ddl.getParent());
    try (InputStream in = getClass().getResourceAsStream("/ddl/atelier.sql")) {
      Files.copy(in, ddl);
    }
    project = root.resolve("clients/test");
    Path yml = project.resolve("backend/src/main/resources/application.yml");
    Files.createDirectories(yml.getParent());
    Files.writeString(yml, "spring:\n  datasource:\n    url: jdbc:postgresql://localhost:1/aucune\n");
    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl("jdbc:postgresql://localhost:1/aucune");
    jdbc = new JdbcTemplate(ds);
  }

  @AfterEach
  void close() {
    executor.shutdownNow();
  }

  private AtelierService service() {
    return new AtelierService(AtelierProject.load(project), jdbc, executor);
  }

  private static MetaColumn column(AtelierService s, String table, String column) {
    return s.portal().current().model().table(table).orElseThrow().columns().stream()
        .filter(c -> c.name().equals(column)).findFirst().orElseThrow();
  }

  @Test
  void sansAnalyseLesCorrectionsSontRefusees() throws Exception {
    Files.writeString(project.resolve("overrides.json"), "{}\n");
    byte[] before = Files.readAllBytes(project.resolve("overrides.json"));
    AtelierService s = service();

    assertThatThrownBy(() -> s.apply(new Correction.TableLabel("PERSONNE", "X")))
        .isInstanceOfSatisfying(AtelierService.Refus.class, e -> {
          assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
          assertThat(e.getMessage()).startsWith("Relancez l'analyse");
        });
    assertThatThrownBy(() -> s.applyCsv("table;colonne;libellé\nPERSONNE;NOM;Nom\n"))
        .isInstanceOfSatisfying(AtelierService.Refus.class,
            e -> assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT));
    assertThat(Files.readAllBytes(project.resolve("overrides.json"))).isEqualTo(before);
    assertThat(s.project().etat()).isEqualTo("vide");
  }

  @Test
  void codesDuCsvFusionnesAvecLesCodesExistants() {
    AtelierService s = service();
    s.analyse(DDL, null);
    s.apply(new Correction.ColumnCodes("PERSONNE", "VILLE", Map.of("PAR", "Paris")));

    s.applyCsv("table;colonne;libellé;code\nPERSONNE;VILLE;Lyon;LYO\n");

    ColumnView ville = s.columns("PERSONNE").columns().stream().filter(c -> c.name().equals("VILLE"))
        .findFirst().orElseThrow();
    assertThat(ville.codes()).containsExactly(Map.entry("PAR", "Paris"), Map.entry("LYO", "Lyon"));
    assertThat(Overrides.read(project.resolve("overrides.json")).tables().get("PERSONNE").columns().get("VILLE")
        .codes()).containsEntry("PAR", "Paris").containsEntry("LYO", "Lyon");
  }

  private static Map<String, Integer> opening(AtelierService s, String table) {
    Map<String, Integer> out = new java.util.LinkedHashMap<>();
    s.columns(table).columns().stream().filter(ColumnView::opens).forEach(c -> out.put(c.name(), c.opensRank()));
    return out;
  }

  @Test
  void colonnesOuvranteDansLOrdreDesColonnesDAffichage() {
    AtelierService s = service();
    s.analyse(DDL, null);
    s.apply(new Correction.OpenColumns("PERSONNE", java.util.List.of("PRENOM", "NOM")));

    assertThat(opening(s, "PERSONNE")).containsExactly(Map.entry("NOM", 1), Map.entry("PRENOM", 0));
    for (ColumnView c : s.columns("PERSONNE").columns()) {
      assertThat(c.opensRank() != null).isEqualTo(c.opens());
    }
  }

  @Test
  void sansColonneDAffichageListeeLaPremiereColonneOuvre() {
    AtelierService s = service();
    s.analyse(DDL, null);
    // Colonnes de liste sans aucune colonne d'affichage : l'API ouvre par la première colonne de la liste.
    s.apply(new Correction.OpenColumns("PERSONNE", java.util.List.of("DT_NAISS")));
    Overrides o = Overrides.read(project.resolve("overrides.json"));
    Overrides.TableOverride t = o.tables().get("PERSONNE");
    Overrides next = new Overrides(o.centralTable(), Map.of("PERSONNE", new Overrides.TableOverride(t.label(),
        t.displayColumns(), t.columns(), java.util.List.of("VILLE", "NOM"), t.searchColumns(), t.badge())),
        o.links(), o.extraLinks(), o.removedLinks());
    fr.portailgen.core.overrides.OverridesWriter.write(next, project.resolve("overrides.json"));
    s.analyse(DDL, null);

    assertThat(opening(s, "PERSONNE")).containsExactly(Map.entry("VILLE", 0));
  }

  @Test
  void tableCentraleEtFakeConserves() throws Exception {
    Files.writeString(project.resolve("overrides.json"), """
        {
          "centralTable": "CONTRAT",
          "tables": {
            "PERSONNE": {
              "columns": {
                "PRENOM": {"fake": "prenom"}
              }
            }
          }
        }
        """);
    AtelierService s = service();
    s.analyse(DDL, null);

    s.apply(new Correction.ColumnLabel("PERSONNE", "PRENOM", "Prénom usuel"));

    Overrides o = Overrides.read(project.resolve("overrides.json"));
    assertThat(o.centralTable()).isEqualTo("CONTRAT");
    assertThat(o.tables().get("PERSONNE").columns().get("PRENOM").fake()).isEqualTo("prenom");
    assertThat(o.tables().get("PERSONNE").columns().get("PRENOM").label()).isEqualTo("Prénom usuel");
    assertThat(s.portal().current().model().centralTable()).isEqualTo("CONTRAT");
  }

  @Test
  void echecDEcritureLaisseLAncienEtat() throws Exception {
    Files.writeString(project.resolve("overrides.json"), "{}\n");
    AtelierService s = service();
    s.analyse(DDL, null);
    byte[] before = Files.readAllBytes(project.resolve("overrides.json"));
    String label = column(s, "PERSONNE", "NOM").label();
    // metamodel.json remplacé par un répertoire non vide : la mise en place du métamodèle échoue
    Path meta = project.resolve("metamodel.json");
    Files.delete(meta);
    Files.createDirectories(meta.resolve("bloque"));

    assertThatThrownBy(() -> s.apply(new Correction.ColumnLabel("PERSONNE", "NOM", "Nom de famille")))
        .isInstanceOfSatisfying(AtelierService.Refus.class,
            e -> assertThat(e.status()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR));

    assertThat(Files.readAllBytes(project.resolve("overrides.json"))).isEqualTo(before);
    assertThat(column(s, "PERSONNE", "NOM").label()).isEqualTo(label);
    assertThat(project.resolve("metamodel.json.tmp")).doesNotExist();
  }

  @Test
  void retraitDUnPointDEntreeImplicitMaterialiseLaListe() {
    AtelierService s = service();
    s.analyse(DDL, null);

    s.apply(new Correction.EntryPoint("PERSONNE", false, null));

    var m = s.portal().current().model();
    assertThat(m.isEntryPoint("PERSONNE")).isFalse();
    assertThat(m.isEntryPoint("CONTRAT")).isTrue();
    assertThat(Overrides.read(project.resolve("overrides.json")).entryPoints()).containsExactly("CONTRAT");
  }

  @Test
  void ajoutDUnPointDEntreeImplicitNeChangeRien() throws Exception {
    AtelierService s = service();
    s.analyse(DDL, null);

    s.apply(new Correction.EntryPoint("PERSONNE", true, null));

    var m = s.portal().current().model();
    assertThat(m.isEntryPoint("PERSONNE")).isTrue();
    assertThat(m.isEntryPoint("CONTRAT")).isTrue();
    assertThat(m.entryPoints()).isEmpty();
  }

  @Test
  void seulsLesNouveauxAvertissementsSontRendus() throws Exception {
    Files.writeString(project.resolve("overrides.json"),
        "{\"tables\": {\"DISPARUE\": {\"label\": \"X\"}}}\n");
    AtelierService s = service();
    var bilan = s.analyse(DDL, null);
    assertThat(bilan.warnings()).isNotEmpty();

    assertThat(s.apply(new Correction.TableLabel("PERSONNE", "Personne"))).isEmpty();
    assertThat(s.applyCsv("table;colonne;libellé\nPERSONNE;NOM;Nom de famille\n")).isEmpty();
  }
}
