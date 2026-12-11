package fr.portailgen.api;

import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaShortcut;
import fr.portailgen.core.model.SqlType;
import fr.portailgen.core.search.SearchNormalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Construit le SQL a partir du seul metamodele (identifiants toujours quotes, valeurs toujours liees). */
public final class SqlBuilder {

  /** paramColumns : colonnes dont la valeur est liee, dans l'ordre (LIMIT/OFFSET non inclus). */
  public record Query(String sql, List<String> paramColumns) {
  }

  /**
   * Filtre de recherche : sql est le fragment WHERE et params ses valeurs liées ; rankSql est l'expression de
   * rang (0 égal, 1 commence par, 2 contient) et rankParams ses valeurs liées, vides si la table n'a aucune colonne
   * texte de recherche (rankSql est alors null).
   */
  public record SearchClause(String sql, List<Object> params, String rankSql, List<Object> rankParams) {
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
    Set<String> needed = new HashSet<>(t.primaryKey());
    needed.addAll(linkCols);
    needed.addAll(t.listColumns());
    needed.addAll(t.searchColumns());
    if (t.badge() != null) {
      needed.add(t.badge().column());
    }
    return t.columns().stream().filter(c -> !c.hidden() || needed.contains(c.name())).toList();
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

  /** Colonne de la cible jointe : celle du lien via(toColumn), à défaut la clé primaire de la cible. */
  private String joinColumn(MetaShortcut s, MetaTable target) {
    if (model != null) {
      for (MetaLink l : model.linksFrom(s.via())) {
        if (l.toTable().equals(target.name()) && l.fromColumns().equals(List.of(s.toColumn()))
            && l.toColumns().size() == 1) {
          return l.toColumns().get(0);
        }
      }
    }
    return target.primaryKey().get(0);
  }

  private String shortcutFrom(MetaShortcut s, MetaTable via, MetaTable target) {
    return " FROM " + tbl(via.name()) + " v JOIN " + tbl(target.name()) + " t ON t." + quote(joinColumn(s, target))
        + " = v." + quote(s.toColumn()) + " WHERE v." + quote(s.fromColumn()) + " = ?";
  }

  /**
   * Raccourci : une ligne par ligne de via liée à la fiche, avec la ligne cible ; colonnes de via aliasées
   * {@code "via:<COLONNE>"}. Un seul paramètre lié (la valeur de fromColumn), puis LIMIT et OFFSET.
   */
  public Query selectShortcut(MetaShortcut s, MetaTable via, MetaTable target, int page, int size) {
    List<String> cols = new ArrayList<>();
    for (MetaColumn c : selectedColumns(target)) {
      cols.add("t." + quote(c.name()));
    }
    for (String c : s.viaColumns()) {
      cols.add("v." + quote(c) + " AS " + quote("via:" + c));
    }
    List<String> order = new ArrayList<>();
    target.primaryKey().forEach(c -> order.add("t." + quote(c)));
    List<String> viaOrder = via.primaryKey().isEmpty() ? s.viaColumns() : via.primaryKey();
    viaOrder.forEach(c -> order.add("v." + quote(c)));
    String orderBy = order.isEmpty() ? "" : " ORDER BY " + String.join(", ", order);
    return new Query("SELECT " + String.join(", ", cols) + shortcutFrom(s, via, target) + orderBy
        + " LIMIT ? OFFSET ?", List.of(s.fromColumn()));
  }

  public Query countShortcut(MetaShortcut s, MetaTable via, MetaTable target) {
    return new Query("SELECT COUNT(*)" + shortcutFrom(s, via, target), List.of(s.fromColumn()));
  }

  /** Valeurs de colonnes arbitraires (meme hors selection) de la ligne designee par sa cle. */
  public Query selectValuesById(MetaTable t, List<String> columns) {
    if (t.primaryKey().isEmpty()) {
      throw new IllegalArgumentException("table sans cle primaire : " + t.name());
    }
    return new Query("SELECT " + columns.stream().map(SqlBuilder::quote).collect(Collectors.joining(", "))
        + " FROM " + tbl(t.name()) + " WHERE " + where(t.primaryKey()), t.primaryKey());
  }

  private static boolean isText(MetaColumn c) {
    return c.type() == SqlType.STRING || c.type() == SqlType.TEXT;
  }

  private static List<MetaColumn> searchColumns(MetaTable t) {
    return t.searchColumns().stream().map(n -> column(t, n)).toList();
  }

  /**
   * Chaque terme doit correspondre à au moins une colonne de recherche : sous-chaîne sans casse ni accents pour
   * une colonne texte, égalité exacte pour les autres. Aucune valeur n'apparaît dans le SQL.
   */
  public SearchClause searchClause(MetaTable t, List<String> rawTerms, String rawQuery) {
    List<MetaColumn> cols = searchColumns(t);
    List<String> perTerm = new ArrayList<>();
    List<Object> params = new ArrayList<>();
    for (String raw : rawTerms) {
      String term = raw.trim();
      List<String> alternatives = new ArrayList<>();
      for (MetaColumn c : cols) {
        if (isText(c)) {
          alternatives.add(SearchNormalizer.sqlExpr(quote(c.name())) + " LIKE ? ESCAPE '\\'");
          params.add("%" + SearchNormalizer.escapeLike(SearchNormalizer.normalize(term)) + "%");
        } else {
          alternatives.add("CAST(" + quote(c.name()) + " AS TEXT) = ?");
          params.add(term);
        }
      }
      perTerm.add("(" + String.join(" OR ", alternatives) + ")");
    }
    List<MetaColumn> textCols = cols.stream().filter(SqlBuilder::isText).toList();
    if (textCols.isEmpty()) {
      return new SearchClause(String.join(" AND ", perTerm), params, null, List.of());
    }
    String full = SearchNormalizer.normalize(rawQuery.trim());
    List<Object> rankParams = new ArrayList<>();
    List<String> exact = new ArrayList<>();
    List<String> prefix = new ArrayList<>();
    for (MetaColumn c : textCols) {
      exact.add(SearchNormalizer.sqlExpr(quote(c.name())) + " = ?");
      rankParams.add(full);
    }
    for (MetaColumn c : textCols) {
      prefix.add(SearchNormalizer.sqlExpr(quote(c.name())) + " LIKE ? ESCAPE '\\'");
      rankParams.add(SearchNormalizer.escapeLike(full) + "%");
    }
    String rank = "CASE WHEN " + String.join(" OR ", exact) + " THEN 0 WHEN " + String.join(" OR ", prefix)
        + " THEN 1 ELSE 2 END";
    return new SearchClause(String.join(" AND ", perTerm), params, rank, rankParams);
  }

  /** Page de recherche : rang (égal, commence par, contient) puis clé ; LIMIT et OFFSET liés en dernier. */
  public Query selectSearchPage(MetaTable t, SearchClause c) {
    String order = (c.rankSql() == null ? "" : c.rankSql() + ", ") + orderBy(t);
    return new Query("SELECT " + selectList(t) + " FROM " + tbl(t.name()) + " WHERE " + c.sql() + " ORDER BY "
        + order + " LIMIT ? OFFSET ?", List.of());
  }

  public Query countSearch(MetaTable t, SearchClause c) {
    return new Query("SELECT COUNT(*) FROM " + tbl(t.name()) + " WHERE " + c.sql(), List.of());
  }

  static MetaColumn column(MetaTable t, String name) {
    return t.columns().stream().filter(c -> c.name().equals(name)).findFirst()
        .orElseThrow(() -> new IllegalStateException("colonne inconnue " + t.name() + "." + name));
  }
}
