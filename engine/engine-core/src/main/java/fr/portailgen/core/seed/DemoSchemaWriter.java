package fr.portailgen.core.seed;

import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import javax.sql.DataSource;

/**
 * Recrée dans la base de démonstration le schéma décrit par un {@link MetaModel}. Seule écriture
 * du lot 1 : ne doit jamais viser une base cliente.
 */
public final class DemoSchemaWriter {

  /** Table repère créée par le premier seed : seule garantie que la base est bien une base de démonstration. */
  public static final String MARKER_TABLE = "portailgen_demo";

  /** La base cible contient déjà des tables du modèle sans avoir été créée par un seed précédent. */
  public static final class NotADemoDatabaseException extends IllegalStateException {
    private final List<String> tables;

    public NotADemoDatabaseException(String message) {
      this(message, List.of());
    }

    public NotADemoDatabaseException(String message, List<String> tables) {
      super(message);
      this.tables = List.copyOf(tables);
    }

    /** Tables du modèle déjà présentes dans la base. */
    public List<String> tables() {
      return tables;
    }
  }

  /** @return avertissements (contraintes non créées) ; vide si tout est reproduit. */
  public List<String> recreate(DataSource ds, MetaModel model) {
    return recreate(ds, model, false);
  }

  /**
   * @param force si vrai, recrée même si des tables du modèle existent sans table repère
   * @return avertissements (contraintes non créées) ; vide si tout est reproduit.
   */
  public List<String> recreate(DataSource ds, MetaModel model, boolean force) {
    if (!force) {
      checkDemoDatabase(ds, model);
    }
    List<String> statements = new ArrayList<>();
    statements.add("CREATE TABLE IF NOT EXISTS " + q(MARKER_TABLE) + " (created_at timestamp DEFAULT now())");
    for (MetaTable t : model.tables()) {
      statements.add("DROP TABLE IF EXISTS " + q(t.name()) + " CASCADE");
    }
    for (MetaTable t : model.tables()) {
      statements.add(createTable(t));
    }
    List<String> warnings = new ArrayList<>();
    int n = 0;
    for (MetaLink l : model.links()) {
      // Les liens par convention (ou manuels) restent sans contrainte, comme dans la réalité.
      if (l.source() != LinkSource.DECLARED_FK) {
        continue;
      }
      MetaTable to = model.table(l.toTable()).orElse(null);
      MetaTable from = model.table(l.fromTable()).orElse(null);
      if (from == null || to == null) {
        continue;
      }
      // PostgreSQL exige une cible unique : la contrainte ne vise que la clé primaire, colonnes
      // réordonnées si besoin (les paires de colonnes restent appariées).
      List<String> fromCols = new ArrayList<>();
      List<String> toCols = to.primaryKey();
      boolean pkTarget = toCols.size() == l.toColumns().size() && !toCols.isEmpty()
          && new HashSet<>(toCols).equals(new HashSet<>(l.toColumns()))
          && l.fromColumns().size() == l.toColumns().size();
      if (pkTarget) {
        for (String pk : toCols) {
          fromCols.add(l.fromColumns().get(l.toColumns().indexOf(pk)));
        }
      } else {
        warnings.add("Clé étrangère " + l.id() + " : la cible " + l.toTable() + "(" + String.join(", ", l.toColumns())
            + ") n'est pas sa clé primaire, contrainte non créée");
        continue;
      }
      String name = ("FK_" + (++n) + "_" + l.fromTable());
      statements.add("ALTER TABLE " + q(l.fromTable()) + " ADD CONSTRAINT "
          + q(name.length() > 63 ? name.substring(0, 63) : name) + " FOREIGN KEY ("
          + cols(fromCols) + ") REFERENCES " + q(l.toTable()) + " (" + cols(toCols) + ")"
          + (l.kind() == LinkKind.COMPOSITION ? " ON DELETE CASCADE" : ""));
    }
    for (MetaTable t : model.tables()) {
      if (t.label() != null) {
        statements.add("COMMENT ON TABLE " + q(t.name()) + " IS " + lit(t.label()));
      }
      for (MetaColumn c : t.columns()) {
        if (c.label() != null) {
          statements.add("COMMENT ON COLUMN " + q(t.name()) + "." + q(c.name()) + " IS " + lit(c.label()));
        }
      }
    }
    try (Connection c = ds.getConnection()) {
      c.setAutoCommit(false);
      try (Statement s = c.createStatement()) {
        for (String sql : statements) {
          s.execute(sql);
        }
        c.commit();
      } catch (SQLException e) {
        c.rollback();
        throw e;
      }
    } catch (SQLException e) {
      throw new IllegalStateException("Création du schéma de démonstration impossible : " + e.getMessage(), e);
    }
    return warnings;
  }

  private static void checkDemoDatabase(DataSource ds, MetaModel model) {
    List<String> existing = new ArrayList<>();
    boolean marker = false;
    try (Connection c = ds.getConnection(); Statement s = c.createStatement();
        java.sql.ResultSet rs = s.executeQuery(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema()")) {
      java.util.Set<String> names = new HashSet<>();
      while (rs.next()) {
        names.add(rs.getString(1));
      }
      marker = names.contains(MARKER_TABLE);
      for (MetaTable t : model.tables()) {
        if (names.contains(t.name())) {
          existing.add(t.name());
        }
      }
    } catch (SQLException e) {
      throw new IllegalStateException("Lecture de la base cible impossible : " + e.getMessage(), e);
    }
    if (!marker && !existing.isEmpty()) {
      throw new NotADemoDatabaseException("La base cible contient déjà des tables du modèle (" + String.join(", ", existing)
          + ") et n'a pas été créée par `seed` : refus de les supprimer. Utilisez une base de démonstration vide, "
          + "ou --force si vous êtes certain de pouvoir écraser ces tables.", existing);
    }
  }

  private static String createTable(MetaTable t) {
    List<String> parts = new ArrayList<>();
    for (MetaColumn c : t.columns()) {
      parts.add(q(c.name()) + " " + sqlType(c) + (c.nullable() ? "" : " NOT NULL"));
    }
    if (!t.primaryKey().isEmpty()) {
      parts.add("PRIMARY KEY (" + cols(t.primaryKey()) + ")");
    }
    return "CREATE TABLE " + q(t.name()) + " (" + String.join(", ", parts) + ")";
  }

  static String sqlType(MetaColumn c) {
    return switch (c.type()) {
      case STRING -> "varchar(" + (c.length() != null && c.length() > 0 ? c.length() : 255) + ")";
      case TEXT, OTHER -> "text";
      case INTEGER -> "bigint";
      case DECIMAL -> c.precision() != null && c.precision() > 0
          ? "numeric(" + c.precision() + "," + (c.scale() == null ? 0 : c.scale()) + ")" : "numeric";
      case DATE -> "date";
      case TIMESTAMP -> "timestamp";
      case BOOLEAN -> "boolean";
    };
  }

  static String q(String identifier) {
    return "\"" + identifier.replace("\"", "\"\"") + "\"";
  }

  static String cols(List<String> names) {
    return names.stream().map(DemoSchemaWriter::q).collect(Collectors.joining(", "));
  }

  private static String lit(String s) {
    return "'" + s.replace("'", "''") + "'";
  }
}
