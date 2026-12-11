package fr.portailgen.api;

import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaShortcut;
import fr.portailgen.core.model.MetaTable;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/** Acces en lecture seule, pilote par le metamodele. */
public final class RowRepository {

  private final JdbcTemplate jdbc;
  /** Exécute les requêtes de recherche ; porte un délai d'exécution JDBC si demandé (sinon = jdbc). */
  private final JdbcTemplate searchJdbc;
  private final MetaModel model;
  private final SqlBuilder sql;

  public RowRepository(JdbcTemplate jdbc, MetaModel model) {
    this(jdbc, model, null);
  }

  /** schema : schéma PostgreSQL qualifiant les tables (null = schéma par défaut de la connexion). */
  public RowRepository(JdbcTemplate jdbc, MetaModel model, String schema) {
    this(jdbc, model, schema, null);
  }

  /**
   * searchTimeout : délai d'exécution JDBC (arrondi à la seconde supérieure, minimum 1 s) appliqué aux seules requêtes
   * de recherche, pour que le serveur abandonne une requête lente dont le client a cessé d'attendre ; null = aucun.
   */
  public RowRepository(JdbcTemplate jdbc, MetaModel model, String schema, java.time.Duration searchTimeout) {
    this.jdbc = jdbc;
    if (searchTimeout == null || jdbc.getDataSource() == null) {
      this.searchJdbc = jdbc;
    } else {
      JdbcTemplate t = new JdbcTemplate(jdbc.getDataSource());
      t.setQueryTimeout((int) Math.max(1, (searchTimeout.toMillis() + 999) / 1000));
      this.searchJdbc = t;
    }
    this.model = model;
    this.sql = new SqlBuilder(model, schema);
  }

  private MetaTable table(String name) {
    return model.table(name).orElseThrow(() -> new UnknownObjectException("Table inconnue : " + name));
  }

  /** Conversion chaine vers le type Java de la colonne ; null si impossible. */
  private static Object convert(MetaColumn c, String v) {
    try {
      return switch (c.type()) {
        case INTEGER -> Long.valueOf(v.trim());
        case DECIMAL -> new BigDecimal(v.trim());
        case DATE -> LocalDate.parse(v.trim());
        case TIMESTAMP -> LocalDateTime.parse(v.trim().replace(' ', 'T'));
        case BOOLEAN -> {
          String s = v.trim().toLowerCase();
          if (s.equals("true") || s.equals("false")) {
            yield Boolean.valueOf(s);
          }
          throw new IllegalArgumentException(v);
        }
        default -> v;
      };
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static List<Object> convertKey(MetaTable t, List<String> cols, List<String> values) {
    if (values == null || values.size() != cols.size()) {
      return null;
    }
    List<Object> out = new ArrayList<>();
    for (int i = 0; i < cols.size(); i++) {
      if (values.get(i) == null) {
        return null;
      }
      Object o = convert(SqlBuilder.column(t, cols.get(i)), values.get(i));
      if (o == null) {
        return null;
      }
      out.add(o);
    }
    return out;
  }

  private Map<String, Object> mapRow(MetaTable t, ResultSet rs) throws SQLException {
    Map<String, Object> row = new LinkedHashMap<>();
    for (MetaColumn c : sql.selectedColumns(t)) {
      row.put(c.name(), rs.getObject(c.name()));
    }
    return row;
  }

  private static void checkPaging(int page, int size) {
    if (page < 0 || size < 1) {
      throw new IllegalArgumentException("pagination invalide");
    }
  }

  private static Object[] withPaging(List<Object> params, int page, int size) {
    List<Object> all = new ArrayList<>(params);
    all.add(size);
    all.add((long) page * size);
    return all.toArray();
  }

  public Optional<Map<String, Object>> findById(String tableName, List<String> pk) {
    MetaTable t = table(tableName);
    if (t.primaryKey().isEmpty()) {
      return Optional.empty();
    }
    List<Object> params = convertKey(t, t.primaryKey(), pk);
    if (params == null) {
      return Optional.empty();
    }
    var q = sql.selectById(t);
    return jdbc.query(q.sql(), (rs, i) -> mapRow(t, rs), params.toArray()).stream().findFirst();
  }

  public Page<Map<String, Object>> page(String tableName, int page, int size) {
    MetaTable t = table(tableName);
    checkPaging(page, size);
    if (sql.selectedColumns(t).isEmpty()) {
      return new Page<>(List.of(), page, size, 0);
    }
    Long total = jdbc.queryForObject(sql.countAll(t).sql(), Long.class);
    var items = jdbc.query(sql.selectPage(t, page, size).sql(), (rs, i) -> mapRow(t, rs),
        withPaging(List.of(), page, size));
    return new Page<>(items, page, size, total == null ? 0 : total);
  }

  public long countAll(String tableName) {
    MetaTable t = table(tableName);
    Long total = jdbc.queryForObject(sql.countAll(t).sql(), Long.class);
    return total == null ? 0 : total;
  }

  /**
   * Recherche dans les colonnes de recherche de la table ; terms non normalisés (chacun doit correspondre).
   * Table sans colonne de recherche ou sans terme exploitable : page vide.
   */
  public Page<Map<String, Object>> search(String tableName, List<String> terms, int page, int size) {
    MetaTable t = table(tableName);
    checkPaging(page, size);
    List<String> clean = terms.stream().map(String::trim).filter(x -> !x.isEmpty()).toList();
    if (t.searchColumns().isEmpty() || clean.isEmpty() || sql.selectedColumns(t).isEmpty()) {
      return new Page<>(List.of(), page, size, 0);
    }
    var clause = sql.searchClause(t, clean, String.join(" ", clean));
    Long total = searchJdbc.queryForObject(sql.countSearch(t, clause).sql(), Long.class, clause.params().toArray());
    if (total == null || total == 0 || (long) page * size >= total) {
      // rien à lire : la seconde lecture complète de la table (coûteuse sans index) est évitée
      return new Page<>(List.of(), page, size, total == null ? 0 : total);
    }
    List<Object> params = new ArrayList<>(clause.params());
    params.addAll(clause.rankParams());
    var items = searchJdbc.query(sql.selectSearchPage(t, clause).sql(), (rs, i) -> mapRow(t, rs),
        withPaging(params, page, size));
    return new Page<>(items, page, size, total == null ? 0 : total);
  }

  private MetaLink link(String parentTable, String linkId) {
    table(parentTable);
    MetaLink l = model.links().stream().filter(x -> x.id().equals(linkId)).findFirst()
        .orElseThrow(() -> new UnknownObjectException("Lien inconnu : " + linkId));
    if (!l.toTable().equals(parentTable)) {
      throw new UnknownObjectException("Lien " + linkId + " ne cible pas " + parentTable);
    }
    return l;
  }

  /** Valeurs des colonnes cibles du lien dans la ligne parent, ou null (parent absent, cle invalide, NULL). */
  private List<Object> parentValues(MetaTable parent, MetaLink l, List<String> parentPk) {
    if (parent.primaryKey().isEmpty()) {
      return null;
    }
    List<Object> key = convertKey(parent, parent.primaryKey(), parentPk);
    if (key == null) {
      return null;
    }
    var q = sql.selectValuesById(parent, l.toColumns());
    List<List<Object>> rows = jdbc.query(q.sql(), (rs, i) -> {
      List<Object> vals = new ArrayList<>();
      for (int k = 1; k <= l.toColumns().size(); k++) {
        vals.add(rs.getObject(k));
      }
      return vals;
    }, key.toArray());
    if (rows.isEmpty() || rows.get(0).contains(null)) {
      return null;
    }
    return rows.get(0);
  }

  /** Valeurs du parent converties vers le type des colonnes enfants ; null si impossible. */
  private static List<Object> toChildParams(MetaTable child, MetaLink l, List<Object> raw) {
    if (raw == null) {
      return null;
    }
    List<String> strings = new ArrayList<>();
    for (Object o : raw) {
      strings.add(RowId.stringify(o));
    }
    return convertKey(child, l.fromColumns(), strings);
  }

  public Page<Map<String, Object>> children(String parentTable, List<String> parentPk, String linkId, int page,
      int size) {
    MetaLink l = link(parentTable, linkId);
    checkPaging(page, size);
    MetaTable child = table(l.fromTable());
    if (sql.selectedColumns(child).isEmpty()) {
      return new Page<>(List.of(), page, size, 0);
    }
    List<Object> vals = toChildParams(child, l, parentValues(table(parentTable), l, parentPk));
    if (vals == null) {
      return new Page<>(List.of(), page, size, 0);
    }
    Long total = jdbc.queryForObject(sql.countChildren(child, l).sql(), Long.class, vals.toArray());
    var items = jdbc.query(sql.selectChildren(child, l, page, size).sql(), (rs, i) -> mapRow(child, rs),
        withPaging(vals, page, size));
    return new Page<>(items, page, size, total == null ? 0 : total);
  }

  public long countChildren(String parentTable, List<String> parentPk, String linkId) {
    MetaLink l = link(parentTable, linkId);
    MetaTable child = table(l.fromTable());
    List<Object> vals = toChildParams(child, l, parentValues(table(parentTable), l, parentPk));
    if (vals == null) {
      return 0;
    }
    Long total = jdbc.queryForObject(sql.countChildren(child, l).sql(), Long.class, vals.toArray());
    return total == null ? 0 : total;
  }

  /** Lien via(fromColumn) -> table du raccourci, qui donne la valeur à comparer. */
  private MetaLink shortcutLink(MetaShortcut s) {
    return model.linksFrom(s.via()).stream()
        .filter(l -> l.toTable().equals(s.table()) && l.fromColumns().equals(List.of(s.fromColumn())))
        .findFirst().orElseThrow(() -> new UnknownObjectException("Lien inconnu : " + s.id()));
  }

  private List<Object> shortcutParams(MetaShortcut s, List<String> parentPk) {
    MetaLink l = shortcutLink(s);
    return toChildParams(table(s.via()), l, parentValues(table(s.table()), l, parentPk));
  }

  /** Lignes de la cible atteintes à travers via, une par ligne de via ; colonnes de via sous « via:COLONNE ». */
  public Page<Map<String, Object>> shortcut(MetaShortcut s, List<String> parentPk, int page, int size) {
    checkPaging(page, size);
    MetaTable via = table(s.via());
    MetaTable target = table(s.targetTable());
    List<Object> vals = shortcutParams(s, parentPk);
    if (vals == null || sql.selectedColumns(target).isEmpty()) {
      return new Page<>(List.of(), page, size, 0);
    }
    Long total = jdbc.queryForObject(sql.countShortcut(s, via, target).sql(), Long.class, vals.toArray());
    if (total == null || total == 0 || (long) page * size >= total) {
      return new Page<>(List.of(), page, size, total == null ? 0 : total);
    }
    var items = jdbc.query(sql.selectShortcut(s, via, target, page, size).sql(), (rs, i) -> {
      Map<String, Object> row = mapRow(target, rs);
      for (String c : s.viaColumns()) {
        row.put("via:" + c, rs.getObject("via:" + c));
      }
      return row;
    }, withPaging(vals, page, size));
    return new Page<>(items, page, size, total);
  }

  public long countShortcut(MetaShortcut s, List<String> parentPk) {
    List<Object> vals = shortcutParams(s, parentPk);
    if (vals == null) {
      return 0;
    }
    Long total = jdbc.queryForObject(sql.countShortcut(s, table(s.via()), table(s.targetTable())).sql(),
        Long.class, vals.toArray());
    return total == null ? 0 : total;
  }
}
