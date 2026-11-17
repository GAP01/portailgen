package fr.portailgen.core.introspect;

import fr.portailgen.core.raw.RawColumn;
import fr.portailgen.core.raw.RawForeignKey;
import fr.portailgen.core.raw.RawSchema;
import fr.portailgen.core.raw.RawTable;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.sql.DataSource;

/** Lit la structure d'une base PostgreSQL vivante (lecture seule) dans le même {@link RawSchema} que le DDL. */
public final class PostgresIntrospector {

  private static final String TABLE_COMMENTS =
      "SELECT c.relname, pg_catalog.obj_description(c.oid, 'pg_class') "
          + "FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
          + "WHERE n.nspname = ? AND c.relkind = 'r'";

  private static final String COLUMN_COMMENTS =
      "SELECT c.relname, a.attname, pg_catalog.col_description(c.oid, a.attnum) "
          + "FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace "
          + "JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid "
          + "WHERE n.nspname = ? AND c.relkind = 'r' AND a.attnum > 0 AND NOT a.attisdropped";

  public RawSchema read(DataSource ds, String schema) {
    try (Connection con = ds.getConnection()) {
      DatabaseMetaData md = con.getMetaData();
      Map<String, String> tableComments = new HashMap<>();
      Map<String, String> columnComments = new HashMap<>();
      try (PreparedStatement ps = con.prepareStatement(TABLE_COMMENTS)) {
        ps.setString(1, schema);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            tableComments.put(rs.getString(1), rs.getString(2));
          }
        }
      }
      try (PreparedStatement ps = con.prepareStatement(COLUMN_COMMENTS)) {
        ps.setString(1, schema);
        try (ResultSet rs = ps.executeQuery()) {
          while (rs.next()) {
            columnComments.put(rs.getString(1) + "\u0000" + rs.getString(2), rs.getString(3));
          }
        }
      }

      List<String> names = new ArrayList<>();
      try (ResultSet rs = md.getTables(null, escape(md, schema), "%", new String[] {"TABLE"})) {
        while (rs.next()) {
          if (schema.equals(rs.getString("TABLE_SCHEM"))) {
            names.add(rs.getString("TABLE_NAME"));
          }
        }
      }

      List<RawTable> tables = new ArrayList<>();
      List<RawForeignKey> fks = new ArrayList<>();
      for (String name : names) {
        tables.add(new RawTable(schema, name, columns(md, schema, name, columnComments),
            primaryKey(md, schema, name), blankToNull(tableComments.get(name))));
        fks.addAll(foreignKeys(md, schema, name));
      }
      return new RawSchema(tables, fks, new ArrayList<>());
    } catch (SQLException e) {
      throw new IllegalStateException("Introspection PostgreSQL impossible : " + e.getMessage(), e);
    }
  }

  private static List<RawColumn> columns(DatabaseMetaData md, String schema, String table,
      Map<String, String> comments) throws SQLException {
    List<RawColumn> cols = new ArrayList<>();
    try (ResultSet rs = md.getColumns(null, escape(md, schema), escape(md, table), "%")) {
      while (rs.next()) {
        if (!schema.equals(rs.getString("TABLE_SCHEM")) || !table.equals(rs.getString("TABLE_NAME"))) {
          continue;
        }
        String name = rs.getString("COLUMN_NAME");
        String type = nativeType(rs.getString("TYPE_NAME"));
        int size = rs.getInt("COLUMN_SIZE");
        boolean hasSize = !rs.wasNull();
        int digits = rs.getInt("DECIMAL_DIGITS");
        boolean hasDigits = !rs.wasNull();
        Integer length = null;
        Integer precision = null;
        Integer scale = null;
        if (type.equals("VARCHAR") || type.equals("CHAR")) {
          // Sans longueur déclarée, le pilote renvoie Integer.MAX_VALUE.
          if (hasSize && size > 0 && size < Integer.MAX_VALUE) {
            length = size;
          }
        } else if (type.equals("NUMERIC")) {
          // NUMERIC sans précision : le pilote renvoie 0 (ou une valeur énorme).
          if (hasSize && size > 0 && size <= 1000) {
            precision = size;
            scale = hasDigits ? digits : 0;
          }
        }
        cols.add(new RawColumn(name, type, length, precision, scale,
            rs.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls,
            blankToNull(comments.get(table + "\u0000" + name))));
      }
    }
    return cols;
  }

  /** Nom SQL standard, en majuscules, compris par la détection de types. */
  static String nativeType(String pgName) {
    return switch (pgName.toLowerCase(Locale.ROOT)) {
      case "int8", "bigserial" -> "BIGINT";
      case "int4", "serial", "int" -> "INTEGER";
      case "int2", "smallserial" -> "SMALLINT";
      case "bool" -> "BOOLEAN";
      case "bpchar" -> "CHAR";
      case "float8" -> "DOUBLE PRECISION";
      case "float4" -> "REAL";
      default -> pgName.toUpperCase(Locale.ROOT);
    };
  }

  private static List<String> primaryKey(DatabaseMetaData md, String schema, String table)
      throws SQLException {
    TreeMap<Integer, String> byseq = new TreeMap<>();
    try (ResultSet rs = md.getPrimaryKeys(null, schema, table)) {
      while (rs.next()) {
        byseq.put(rs.getInt("KEY_SEQ"), rs.getString("COLUMN_NAME"));
      }
    }
    return new ArrayList<>(byseq.values());
  }

  private static List<RawForeignKey> foreignKeys(DatabaseMetaData md, String schema, String table)
      throws SQLException {
    record Part(int seq, String from, String to) {}
    Map<String, List<Part>> parts = new LinkedHashMap<>();
    Map<String, String> target = new HashMap<>();
    Map<String, Boolean> cascade = new HashMap<>();
    try (ResultSet rs = md.getImportedKeys(null, schema, table)) {
      while (rs.next()) {
        String fk = rs.getString("FK_NAME");
        parts.computeIfAbsent(fk, k -> new ArrayList<>()).add(new Part(rs.getInt("KEY_SEQ"),
            rs.getString("FKCOLUMN_NAME"), rs.getString("PKCOLUMN_NAME")));
        target.put(fk, rs.getString("PKTABLE_NAME"));
        cascade.put(fk, rs.getInt("DELETE_RULE") == DatabaseMetaData.importedKeyCascade);
      }
    }
    List<RawForeignKey> result = new ArrayList<>();
    parts.forEach((fk, list) -> {
      list.sort((a, b) -> Integer.compare(a.seq(), b.seq()));
      result.add(new RawForeignKey(fk, table, list.stream().map(Part::from).toList(),
          target.get(fk), list.stream().map(Part::to).toList(), cascade.get(fk)));
    });
    return result;
  }

  /** Échappe {@code _}, {@code %} et le caractère d'échappement : ce sont des jokers LIKE en JDBC. */
  private static String escape(DatabaseMetaData md, String value) throws SQLException {
    String esc = md.getSearchStringEscape();
    return value.replace(esc, esc + esc).replace("_", esc + "_").replace("%", esc + "%");
  }

  private static String blankToNull(String s) {
    return s == null || s.isBlank() ? null : s;
  }
}
