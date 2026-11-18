package fr.portailgen.api;

import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.MetaModel;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Construit le SQL a partir du seul metamodele (identifiants toujours quotes, valeurs toujours liees). */
public final class SqlBuilder {

  /** paramColumns : colonnes dont la valeur est liee, dans l'ordre (LIMIT/OFFSET non inclus). */
  public record Query(String sql, List<String> paramColumns) {
  }

  private final MetaModel model;
  private final String schema;

  public SqlBuilder() {
    this(null, null);
  }

  /** model : sert à retrouver les colonnes de liens sortants (toujours sélectionnées) ; schema : optionnel. */
  public SqlBuilder(MetaModel model, String schema) {
    this.model = model;
    this.schema = schema == null || schema.isBlank() ? null : schema;
  }

  /** Nom de table quoté, qualifié par le schéma configuré le cas échéant. */
  String tbl(String table) {
    return schema == null ? quote(table) : quote(schema) + "." + quote(table);
  }

  /** Colonnes lues : visibles, clé primaire, et colonnes de départ des liens sortants (même masquées). */
  public List<MetaColumn> selectedColumns(MetaTable t) {
    Set<String> linkCols = new HashSet<>();
    if (model != null) {
      for (MetaLink l : model.linksFrom(t.name())) {
        linkCols.addAll(l.fromColumns());
      }
    }
    return t.columns().stream()
        .filter(c -> !c.hidden() || t.primaryKey().contains(c.name()) || linkCols.contains(c.name()))
        .toList();
  }

  static String quote(String id) {
    return "\"" + id.replace("\"", "\"\"") + "\"";
  }

  private String selectList(MetaTable t) {
    return selectedColumns(t).stream()
        .map(c -> quote(c.name()))
        .collect(Collectors.joining(", "));
  }

  private static String where(List<String> cols) {
    return cols.stream().map(c -> quote(c) + " = ?").collect(Collectors.joining(" AND "));
  }

  /** Sans clé primaire : toutes les colonnes lues, pour une pagination stable. */
  private String orderBy(MetaTable t) {
    List<String> cols = t.primaryKey().isEmpty()
        ? selectedColumns(t).stream().map(MetaColumn::name).toList() : t.primaryKey();
    return cols.stream().map(SqlBuilder::quote).collect(Collectors.joining(", "));
  }

  private String pageSuffix(MetaTable t) {
    return " ORDER BY " + orderBy(t) + " LIMIT ? OFFSET ?";
  }

  public Query selectById(MetaTable t) {
    if (t.primaryKey().isEmpty()) {
      throw new IllegalArgumentException("table sans cle primaire : " + t.name());
    }
    return new Query("SELECT " + selectList(t) + " FROM " + tbl(t.name()) + " WHERE " + where(t.primaryKey()),
        t.primaryKey());
  }

  public Query selectPage(MetaTable t, int page, int size) {
    return new Query("SELECT " + selectList(t) + " FROM " + tbl(t.name()) + pageSuffix(t), List.of());
  }

  public Query countAll(MetaTable t) {
    return new Query("SELECT COUNT(*) FROM " + tbl(t.name()), List.of());
  }

  public Query selectChildren(MetaTable child, MetaLink link, int page, int size) {
    return new Query("SELECT " + selectList(child) + " FROM " + tbl(child.name()) + " WHERE "
        + where(link.fromColumns()) + pageSuffix(child), link.fromColumns());
  }

  public Query countChildren(MetaTable child, MetaLink link) {
    return new Query("SELECT COUNT(*) FROM " + tbl(child.name()) + " WHERE " + where(link.fromColumns()),
        link.fromColumns());
  }

  /** Valeurs de colonnes arbitraires (meme hors selection) de la ligne designee par sa cle. */
  public Query selectValuesById(MetaTable t, List<String> columns) {
    if (t.primaryKey().isEmpty()) {
      throw new IllegalArgumentException("table sans cle primaire : " + t.name());
    }
    return new Query("SELECT " + columns.stream().map(SqlBuilder::quote).collect(Collectors.joining(", "))
        + " FROM " + tbl(t.name()) + " WHERE " + where(t.primaryKey()), t.primaryKey());
  }

  static MetaColumn column(MetaTable t, String name) {
    return t.columns().stream().filter(c -> c.name().equals(name)).findFirst()
        .orElseThrow(() -> new IllegalStateException("colonne inconnue " + t.name() + "." + name));
  }
}
