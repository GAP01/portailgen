package fr.portailgen.atelier;

import fr.portailgen.api.PortailContext;
import fr.portailgen.api.SwappablePortailContextSource;
import fr.portailgen.core.ddl.OracleDdlReader;
import fr.portailgen.core.detect.AnalysisReport;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.introspect.PostgresIntrospector;
import fr.portailgen.core.mcd.McdReader;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaModelJson;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.overrides.Correction;
import fr.portailgen.core.overrides.LabelCsvImport;
import fr.portailgen.core.overrides.Overrides;
import fr.portailgen.core.overrides.OverridesMerger;
import fr.portailgen.core.overrides.OverridesWriter;
import fr.portailgen.core.raw.RawSchema;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import org.postgresql.ds.PGSimpleDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Analyse de la source du projet et corrections à chaud : chaque correction relit {@code overrides.json}, l'applique,
 * le réécrit, refusionne avec le schéma détecté gardé en mémoire, réécrit {@code metamodel.json} et remplace le
 * contexte servi sous {@code /api/v1}. Les écritures sont sérialisées (une seule à la fois).
 */
public class AtelierService {

  private static final Logger LOG = LoggerFactory.getLogger(AtelierService.class);
  static final int MAX_VALUES = 200;

  /** Refus à rendre au client avec ce statut et ce message (français). */
  public static final class Refus extends RuntimeException {
    private final HttpStatus status;

    Refus(HttpStatus status, String message) {
      super(message);
      this.status = status;
    }

    public HttpStatus status() {
      return status;
    }
  }

  public record AnalysisSummary(int tables, int columns, int links, String centralTable, List<String> warnings) {
  }

  public record Change(String table, String colonne, String avant, String apres) {
  }

  public record ImportPreview(int lignes, List<Change> changements, List<String> rejetees) {
  }

  public record ColumnView(String name, String label, String detectedLabel, boolean hidden,
      Map<String, String> codes, boolean opens) {
  }

  public record TableColumns(String table, List<ColumnView> columns) {
  }

  public record ValueCount(String value, long count) {
  }

  /** {@code etat} : {@code analyse} (schéma détecté en mémoire), {@code metamodele} (metamodel.json chargé) ou {@code vide}. */
  public record ProjectInfo(String nom, AtelierSource source, String base, String schema, String etat,
      AnalysisSummary bilan) {
  }

  private final JdbcTemplate jdbc;
  private final ExecutorService searchExecutor;
  private final SwappablePortailContextSource portal;
  private volatile AtelierProject project;
  /** Schéma détecté (avant overrides) de la dernière analyse ; null si aucune analyse dans cette session. */
  private volatile AnalysisReport detected;
  private volatile AnalysisSummary lastSummary;
  private volatile String state;

  public AtelierService(AtelierProject project, JdbcTemplate jdbc, ExecutorService searchExecutor) {
    this.project = project;
    this.jdbc = jdbc;
    this.searchExecutor = searchExecutor;
    this.portal = new SwappablePortailContextSource(context(new MetaModel("", List.of(), List.of(), null)));
    this.state = "vide";
    start();
  }

  /** Source fichier lisible : analyse ; sinon metamodel.json existant (corrections refusées jusqu'à l'analyse). */
  private void start() {
    AtelierSource s = project.source();
    if (s != null && s.isFile() && s.path() != null && Files.isReadable(project.resolve(s.path()))) {
      try {
        analyse(s, null);
        return;
      } catch (RuntimeException e) {
        LOG.warn("Analyse automatique impossible : {}", e.getMessage());
      }
    }
    if (Files.isRegularFile(project.metamodel())) {
      portal.replace(context(MetaModelJson.read(project.metamodel())));
      state = "metamodele";
    }
  }

  public SwappablePortailContextSource portal() {
    return portal;
  }

  public ProjectInfo project() {
    AtelierProject p = project;
    return new ProjectInfo(p.name(), p.source(), p.jdbcUrl(), p.schema(), state, lastSummary);
  }

  private PortailContext context(MetaModel m) {
    return PortailContext.of(m, jdbc, project.schema(), searchExecutor);
  }

  private MetaModel model() {
    return portal.current().model();
  }

  public synchronized AnalysisSummary analyse(AtelierSource s, String password) {
    if (s == null || s.type() == null) {
      throw new Refus(HttpStatus.BAD_REQUEST, "Source absente : précisez le type (ddl, mcd ou jdbc).");
    }
    RawSchema raw;
    String label;
    switch (s.type()) {
      case "ddl" -> {
        Path p = file(s, "DDL");
        try {
          raw = new OracleDdlReader().read(p);
        } catch (RuntimeException e) {
          throw new Refus(HttpStatus.BAD_REQUEST, "DDL illisible (" + s.path() + ") : " + e.getMessage());
        }
        label = s.path();
      }
      case "mcd" -> {
        Path p = file(s, "MCD");
        try {
          raw = McdReader.read(p);
        } catch (RuntimeException e) {
          throw new Refus(HttpStatus.BAD_REQUEST, "MCD illisible (" + s.path() + ") : " + e.getMessage());
        }
        label = "mcd:" + p.getFileName();
      }
      case "jdbc" -> {
        if (s.jdbcUrl() == null || s.user() == null || s.schema() == null || password == null) {
          throw new Refus(HttpStatus.BAD_REQUEST,
              "Base : URL JDBC, utilisateur, schéma et mot de passe sont requis.");
        }
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setUrl(s.jdbcUrl());
        ds.setUser(s.user());
        ds.setPassword(password);
        ds.setLoginTimeout(10);
        try {
          raw = new PostgresIntrospector().read(ds, s.schema());
        } catch (RuntimeException e) {
          throw new Refus(HttpStatus.BAD_REQUEST,
              "Connexion ou introspection impossible (" + s.jdbcUrl() + ") : " + e.getMessage());
        }
        if (raw.tables().isEmpty()) {
          throw new Refus(HttpStatus.BAD_REQUEST, "Aucune table trouvée dans le schéma " + s.schema()
              + " (attention à la casse : PostgreSQL distingue public de PUBLIC)");
        }
        label = s.jdbcUrl() + "#" + s.schema();
      }
      default -> throw new Refus(HttpStatus.BAD_REQUEST,
          "Type de source inconnu : " + s.type() + " (attendu : ddl, mcd ou jdbc).");
    }
    AnalysisReport det = new Detector().detect(raw, label);
    AnalysisReport merged = new OverridesMerger().merge(det, readOverrides());
    publish(merged.model());
    detected = det;
    project = project.withSource(s);
    state = "analyse";
    MetaModel m = merged.model();
    lastSummary = new AnalysisSummary(m.tables().size(), m.tables().stream().mapToInt(t -> t.columns().size()).sum(),
        m.links().size(), m.centralTable(), merged.warnings());
    return lastSummary;
  }

  private Path file(AtelierSource s, String kind) {
    if (s.path() == null || s.path().isBlank()) {
      throw new Refus(HttpStatus.BAD_REQUEST, "Chemin du " + kind + " absent.");
    }
    Path p = project.resolve(s.path());
    if (!Files.exists(p)) {
      throw new Refus(HttpStatus.BAD_REQUEST, kind + " introuvable : " + s.path());
    }
    return p;
  }

  private Overrides readOverrides() {
    Path f = project.overrides();
    if (!Files.exists(f)) {
      return Overrides.empty();
    }
    try {
      return Overrides.read(f);
    } catch (RuntimeException e) {
      throw new Refus(HttpStatus.CONFLICT, "Fichier d'overrides invalide (" + f + ") : " + e.getMessage());
    }
  }

  private void publish(MetaModel m) {
    MetaModelJson.write(m, project.metamodel());
    portal.replace(context(m));
  }

  /** Applique une correction ; renvoie les avertissements de la refusion. */
  public synchronized List<String> apply(Correction c) {
    requireAnalysis();
    validate(model(), c);
    return write(c.applyTo(readOverrides()));
  }

  private void requireAnalysis() {
    if (detected == null) {
      throw new Refus(HttpStatus.CONFLICT,
          "Relancez l'analyse : aucun schéma détecté en mémoire, le modèle ne peut pas être corrigé.");
    }
  }

  private List<String> write(Overrides next) {
    OverridesWriter.write(next, project.overrides());
    AnalysisReport merged = new OverridesMerger().merge(detected, next);
    publish(merged.model());
    return merged.warnings();
  }

  /** Table et colonnes visées par la correction : connues du modèle courant, sinon refus (rien n'est écrit). */
  private static void validate(MetaModel m, Correction c) {
    switch (c) {
      case Correction.EntryPoint e -> table(m, e.table());
      case Correction.TableLabel t -> table(m, t.table());
      case Correction.ColumnLabel l -> column(m, l.table(), l.column());
      case Correction.ColumnHidden h -> column(m, h.table(), h.column());
      case Correction.ColumnCodes k -> column(m, k.table(), k.column());
      case Correction.OpenColumns o -> {
        table(m, o.table());
        if (o.columns() != null) {
          o.columns().forEach(col -> column(m, o.table(), col));
        }
      }
    }
  }

  private static MetaTable table(MetaModel m, String table) {
    return m.table(table).orElseThrow(() -> new Refus(HttpStatus.BAD_REQUEST, "Table inconnue : " + table));
  }

  private static MetaColumn column(MetaModel m, String table, String column) {
    return table(m, table).columns().stream().filter(c -> c.name().equals(column)).findFirst()
        .orElseThrow(() -> new Refus(HttpStatus.BAD_REQUEST, "Colonne inconnue : " + table + "." + column));
  }

  private record Parsed(List<Correction> valid, List<Change> changes, List<String> rejected) {
  }

  /** Lit le CSV : corrections valides (codes fusionnés avec ceux de la colonne), changements et lignes rejetées. */
  private Parsed parse(String csv) {
    LabelCsvImport.Result r;
    try {
      r = LabelCsvImport.read(new StringReader(csv == null ? "" : csv));
    } catch (IllegalArgumentException e) {
      throw new Refus(HttpStatus.BAD_REQUEST, e.getMessage());
    }
    MetaModel m = model();
    List<Correction> valid = new ArrayList<>();
    List<Change> changes = new ArrayList<>();
    List<String> rejected = new ArrayList<>(r.rejected());
    for (Correction c : r.corrections()) {
      try {
        validate(m, c);
      } catch (Refus e) {
        rejected.add(e.getMessage());
        continue;
      }
      switch (c) {
        case Correction.TableLabel t -> {
          changes.add(new Change(t.table(), null, table(m, t.table()).label(), t.label()));
          valid.add(c);
        }
        case Correction.ColumnLabel l -> {
          changes.add(new Change(l.table(), l.column(), column(m, l.table(), l.column()).label(), l.label()));
          valid.add(c);
        }
        case Correction.ColumnCodes k -> {
          Map<String, String> codes = new LinkedHashMap<>(column(m, k.table(), k.column()).codes());
          k.codes().forEach((code, lib) -> {
            changes.add(new Change(k.table(), k.column() + " (code " + code + ")", codes.get(code), lib));
            codes.put(code, lib);
          });
          valid.add(new Correction.ColumnCodes(k.table(), k.column(), codes));
        }
        default -> valid.add(c);
      }
    }
    return new Parsed(valid, changes, rejected);
  }

  public ImportPreview previewCsv(String csv) {
    Parsed p = parse(csv);
    return new ImportPreview(p.changes().size() + p.rejected().size(), p.changes(), p.rejected());
  }

  /** Applique toutes les lignes valides en une seule écriture ; les lignes rejetées deviennent des avertissements. */
  public synchronized List<String> applyCsv(String csv) {
    requireAnalysis();
    Parsed p = parse(csv);
    Overrides o = readOverrides();
    for (Correction c : p.valid()) {
      o = c.applyTo(o);
    }
    List<String> warnings = new ArrayList<>(p.rejected());
    warnings.addAll(write(o));
    return warnings;
  }

  /** Toutes les colonnes, masquées comprises, avec libellé courant et libellé détecté (null sans analyse). */
  public TableColumns columns(String tableName) {
    MetaModel m = model();
    MetaTable t = table(m, tableName);
    AnalysisReport det = detected;
    MetaTable dt = det == null ? null : det.model().table(tableName).orElse(null);
    List<ColumnView> cols = new ArrayList<>();
    for (MetaColumn c : t.columns()) {
      String detectedLabel = dt == null ? null : dt.columns().stream().filter(x -> x.name().equals(c.name()))
          .map(MetaColumn::label).findFirst().orElse(null);
      cols.add(new ColumnView(c.name(), c.label(), detectedLabel, c.hidden(), c.codes(),
          t.displayColumns() != null && t.displayColumns().contains(c.name())));
    }
    return new TableColumns(t.name(), cols);
  }

  /** Valeurs distinctes d'une colonne avec leur nombre d'occurrences, les plus fréquentes d'abord (200 au plus). */
  public List<ValueCount> distinctValues(String tableName, String columnName) {
    MetaModel m = model();
    MetaTable t = table(m, tableName);
    MetaColumn c = column(m, tableName, columnName);
    String col = quote(c.name());
    String schema = project.schema();
    String from = schema == null || schema.isBlank() ? quote(t.name()) : quote(schema) + "." + quote(t.name());
    String sql = "SELECT " + col + ", count(*) FROM " + from + " GROUP BY " + col + " ORDER BY 2 DESC LIMIT "
        + MAX_VALUES;
    return jdbc.query(sql, (rs, i) -> new ValueCount(text(rs.getObject(1)), rs.getLong(2)));
  }

  private static String text(Object v) {
    if (v == null) {
      return null;
    }
    return v instanceof BigDecimal b ? b.stripTrailingZeros().toPlainString() : String.valueOf(v);
  }

  private static String quote(String id) {
    return "\"" + id.replace("\"", "\"\"") + "\"";
  }
}
