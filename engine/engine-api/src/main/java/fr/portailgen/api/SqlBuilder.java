package fr.portailgen.api;

import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaTable;
import java.util.List;
import java.util.stream.Collectors;

/** Construit le SQL a partir du seul metamodele (identifiants toujours quotes, valeurs toujours liees). */
public final class SqlBuilder {

  /** paramColumns : colonnes dont la valeur est liee, dans l'ordre (LIMIT/OFFSET non inclus). */
  public record Query(String sql, List<String> paramColumns) {
  }

  static String quote(String id) {
    return "\"" + id.replace("\"", "\"\"") + "\"";
  }

  private static String selectList(MetaTable t) {
    return t.columns().stream()
        .filter(c -> !c.hidden() || t.primaryKey().contains(c.name()))
        .map(c -> quote(c.name()))
        .collect(Collectors.joining(", "));
  }

  private static String where(List<String> cols) {
    return cols.stream().map(c -> quote(c) + " = ?").collect(Collectors.joining(" AND "));
  }

  private static String orderBy(MetaTable t) {
    List<String> cols = t.primaryKey().isEmpty() ? List.of(t.columns().get(0).name()) : t.primaryKey();
    return cols.stream().map(SqlBuilder::quote).collect(Collectors.joining(", "));
  }

  private static String pageSuffix(MetaTable t) {
    return " ORDER BY " + orderBy(t) + " LIMIT ? OFFSET ?";
  }

  public Query selectById(MetaTable t) {
    if (t.primaryKey().isEmpty()) {
      throw new IllegalArgumentException("table sans cle primaire : " + t.name());
    }
    return new Query("SELECT " + selectList(t) + " FROM " + quote(t.name()) + " WHERE " + where(t.primaryKey()),
        t.primaryKey());
  }

  public Query selectPage(MetaTable t, int page, int size) {
    return new Query("SELECT " + selectList(t) + " FROM " + quote(t.name()) + pageSuffix(t), List.of());
  }

  public Query countAll(MetaTable t) {
    return new Query("SELECT COUNT(*) FROM " + quote(t.name()), List.of());
  }

  public Query selectChildren(MetaTable child, MetaLink link, int page, int size) {
    return new Query("SELECT " + selectList(child) + " FROM " + quote(child.name()) + " WHERE "
        + where(link.fromColumns()) + pageSuffix(child), link.fromColumns());
  }

  public Query countChildren(MetaTable child, MetaLink link) {
    return new Query("SELECT COUNT(*) FROM " + quote(child.name()) + " WHERE " + where(link.fromColumns()),
        link.fromColumns());
  }

  /** Valeurs de colonnes arbitraires (meme hors selection) de la ligne designee par sa cle. */
  public Query selectValuesById(MetaTable t, List<String> columns) {
    if (t.primaryKey().isEmpty()) {
      throw new IllegalArgumentException("table sans cle primaire : " + t.name());
    }
    return new Query("SELECT " + columns.stream().map(SqlBuilder::quote).collect(Collectors.joining(", "))
        + " FROM " + quote(t.name()) + " WHERE " + where(t.primaryKey()), t.primaryKey());
  }

  static MetaColumn column(MetaTable t, String name) {
    return t.columns().stream().filter(c -> c.name().equals(name)).findFirst()
        .orElseThrow(() -> new IllegalStateException("colonne inconnue " + t.name() + "." + name));
  }
}
