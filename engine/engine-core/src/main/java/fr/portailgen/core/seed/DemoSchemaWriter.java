package fr.portailgen.core.seed;

import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import javax.sql.DataSource;

/**
 * Recrée dans la base de démonstration le schéma décrit par un {@link MetaModel}. Seule écriture
 * du lot 1 : ne doit jamais viser une base cliente.
 */
public final class DemoSchemaWriter {

  public void recreate(DataSource ds, MetaModel model) {
    List<String> statements = new ArrayList<>();
    for (MetaTable t : model.tables()) {
      statements.add("DROP TABLE IF EXISTS " + q(t.name()) + " CASCADE");
    }
    for (MetaTable t : model.tables()) {
      statements.add(createTable(t));
    }
    int n = 0;
    for (MetaLink l : model.links()) {
      // Les liens par convention (ou manuels) restent sans contrainte, comme dans la réalité.
      if (l.source() != LinkSource.DECLARED_FK) {
        continue;
      }
      MetaTable to = model.table(l.toTable()).orElse(null);
      MetaTable from = model.table(l.fromTable()).orElse(null);
      // PostgreSQL exige une cible unique : on ne crée la contrainte que vers la clé primaire.
      if (from == null || to == null || !l.toColumns().equals(to.primaryKey())) {
        continue;
      }
      String name = ("FK_" + (++n) + "_" + l.fromTable());
      statements.add("ALTER TABLE " + q(l.fromTable()) + " ADD CONSTRAINT "
          + q(name.length() > 63 ? name.substring(0, 63) : name) + " FOREIGN KEY ("
          + cols(l.fromColumns()) + ") REFERENCES " + q(l.toTable()) + " (" + cols(l.toColumns()) + ")");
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
