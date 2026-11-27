package fr.portailgen.core.index;

import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.SqlType;
import fr.portailgen.core.search.SearchNormalizer;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** Génère le script SQL d'index recommandés, à remettre au DBA. Jamais exécuté par l'outil. */
public final class IndexScriptWriter {

  private static final int MAX_NAME = 63;

  public String write(MetaModel model, String schema) {
    StringBuilder sb = new StringBuilder();
    sb.append("-- Script à remettre au DBA : index recommandés pour le portail.\n");
    sb.append("-- Généré par portailgen (index-script) ; jamais exécuté par l'outil.\n");
    sb.append("-- Les index accélèrent la navigation entre objets liés et la recherche ;\n");
    sb.append("-- ils sont facultatifs mais conseillés sur une base volumineuse.\n\n");

    sb.append("-- ==== Liens ====\n");
    for (MetaLink l : model.links()) {
      Optional<MetaTable> from = model.table(l.fromTable());
      if (from.isEmpty() || isPrimaryKeyPrefix(from.get(), l.fromColumns())) {
        continue;
      }
      String name = indexName(l.fromTable() + "_" + String.join("_", l.fromColumns()));
      sb.append("-- Navigation ").append(l.fromTable()).append(" vers ").append(l.toTable()).append("\n");
      sb.append("CREATE INDEX IF NOT EXISTS ").append(quote(name)).append(" ON ")
          .append(qualified(schema, l.fromTable())).append(" (")
          .append(l.fromColumns().stream().map(IndexScriptWriter::quote).collect(Collectors.joining(", ")))
          .append(");\n");
    }

    sb.append("\n-- ==== Recherche ====\n");
    sb.append("CREATE EXTENSION IF NOT EXISTS pg_trgm;\n");
    for (MetaTable t : model.tables()) {
      for (String c : t.searchColumns()) {
        if (!isText(t, c)) {
          continue;
        }
        String name = indexName(t.name() + "_" + c + "_trgm");
        sb.append("-- Recherche « contient » insensible à la casse et aux accents sur ")
            .append(t.name()).append(".").append(c).append("\n");
        sb.append("CREATE INDEX IF NOT EXISTS ").append(quote(name)).append(" ON ")
            .append(qualified(schema, t.name())).append(" USING gin (")
            .append(SearchNormalizer.sqlExpr(quote(c))).append(" gin_trgm_ops);\n");
      }
    }
    return sb.toString();
  }

  private static boolean isPrimaryKeyPrefix(MetaTable t, List<String> cols) {
    List<String> pk = t.primaryKey();
    return !pk.isEmpty() && cols.size() <= pk.size() && pk.subList(0, cols.size()).equals(cols);
  }

  private static boolean isText(MetaTable t, String column) {
    for (MetaColumn c : t.columns()) {
      if (c.name().equals(column)) {
        return c.type() == SqlType.STRING || c.type() == SqlType.TEXT;
      }
    }
    return false;
  }

  private static String indexName(String core) {
    String n = "ix_" + core;
    return n.length() <= MAX_NAME ? n : n.substring(0, MAX_NAME);
  }

  private static String qualified(String schema, String table) {
    return schema == null ? quote(table) : quote(schema) + "." + quote(table);
  }

  private static String quote(String id) {
    return "\"" + id.replace("\"", "\"\"") + "\"";
  }
}
