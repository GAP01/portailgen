package fr.portailgen.api;

import fr.portailgen.api.dto.Cell;
import fr.portailgen.api.dto.ColumnInfo;
import fr.portailgen.api.dto.LinkRef;
import fr.portailgen.api.dto.RowSummary;
import fr.portailgen.api.dto.TablePage;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaShortcut;
import fr.portailgen.core.model.MetaTable;
import java.math.BigDecimal;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Construit les DTO de liste (colonnes, lignes, cellules et liens) depuis le métamodèle ; partagé par les listes, les
 * relations et la recherche.
 */
public final class TablePages {

  /** Tri des libellés à la française : accents et casse ignorés au premier niveau (« Échéance » avant « Versement »). */
  public static final Comparator<String> LABEL_ORDER = frenchOrder();

  private static Comparator<String> frenchOrder() {
    Collator c = Collator.getInstance(Locale.FRENCH);
    c.setStrength(Collator.TERTIARY);
    return c::compare;
  }

  private final MetaModel model;

  public TablePages(MetaModel model) {
    this.model = model;
  }

  /** Valeur JSON : dates ISO-8601, décimaux en chaîne, entiers en nombre. */
  static Object json(Object v) {
    if (v == null) {
      return null;
    }
    if (v instanceof java.sql.Timestamp ts) {
      return ts.toLocalDateTime().toString();
    }
    if (v instanceof java.sql.Date d) {
      return d.toLocalDate().toString();
    }
    if (v instanceof BigDecimal b) {
      return b.toPlainString();
    }
    if (v instanceof Number || v instanceof Boolean || v instanceof String) {
      return v;
    }
    return v.toString();
  }

  /** Colonnes de liste de la table ; à défaut de colonnes de liste, les colonnes d'affichage. */
  private static List<MetaColumn> listColumns(MetaTable t) {
    List<String> names = t.listColumns().isEmpty() ? t.displayColumns() : t.listColumns();
    List<MetaColumn> out = new ArrayList<>();
    for (String n : names) {
      t.columns().stream().filter(c -> c.name().equals(n)).findFirst().ifPresent(out::add);
    }
    return out;
  }

  public List<ColumnInfo> columns(MetaTable t) {
    List<MetaColumn> cols = listColumns(t);
    boolean openable = !t.primaryKey().isEmpty();
    boolean anyDisplay = cols.stream().anyMatch(c -> t.displayColumns().contains(c.name()));
    List<ColumnInfo> out = new ArrayList<>();
    for (int i = 0; i < cols.size(); i++) {
      MetaColumn c = cols.get(i);
      boolean opens = openable && (anyDisplay ? t.displayColumns().contains(c.name()) : i == 0);
      out.add(new ColumnInfo(c.name(), c.label(), c.type().name(), opens));
    }
    return out;
  }

  /** Une ligne de liste : identifiant, libellé, et une cellule par colonne de {@link #columns}. */
  public RowSummary summary(MetaTable t, Map<String, Object> row) {
    Map<String, LinkRef> links = outgoingLinks(t, row);
    List<Cell> cells = new ArrayList<>();
    for (MetaColumn c : listColumns(t)) {
      cells.add(new Cell(json(row.get(c.name())), c.codeLabel(row.get(c.name())), links.get(c.name())));
    }
    return new RowSummary(idOf(t, row), display(t, row), cells);
  }

  public TablePage page(MetaTable t, Page<Map<String, Object>> p) {
    return new TablePage(columns(t), p.items().stream().map(r -> summary(t, r)).toList(), p.page(), p.size(),
        p.total());
  }

  /**
   * Page d'un raccourci : colonnes de via (« via:COLONNE », sans lien) puis colonnes de liste de la cible ; l'id de
   * chaque ligne est celui de la ligne cible.
   */
  public TablePage shortcutPage(MetaShortcut s, Page<Map<String, Object>> p) {
    MetaTable via = model.table(s.via()).orElseThrow(() -> new UnknownObjectException("Table inconnue"));
    MetaTable target = model.table(s.targetTable()).orElseThrow(() -> new UnknownObjectException("Table inconnue"));
    List<ColumnInfo> targetCols = columns(target);
    java.util.Set<String> targetLabels = new java.util.HashSet<>();
    targetCols.forEach(c -> targetLabels.add(c.label()));
    List<ColumnInfo> cols = new ArrayList<>();
    for (String name : s.viaColumns()) {
      MetaColumn c = via.columns().stream().filter(x -> x.name().equals(name)).findFirst().orElse(null);
      String label = c == null ? name : c.label();
      if (targetLabels.contains(label)) {
        label = via.label() + " : " + label;
      }
      cols.add(new ColumnInfo("via:" + name, label, c == null ? "STRING" : c.type().name(), false));
    }
    cols.addAll(targetCols);
    List<RowSummary> items = new ArrayList<>();
    for (Map<String, Object> row : p.items()) {
      RowSummary base = summary(target, row);
      List<Cell> cells = new ArrayList<>();
      for (String name : s.viaColumns()) {
        cells.add(new Cell(json(row.get("via:" + name)), null, null));
      }
      cells.addAll(base.values());
      items.add(new RowSummary(base.id(), base.display(), cells));
    }
    return new TablePage(cols, items, p.page(), p.size(), p.total());
  }

  /** Cible navigable par colonne de départ de lien sortant (premier lien utilisable de la colonne). */
  Map<String, LinkRef> outgoingLinks(MetaTable t, Map<String, Object> row) {
    Map<String, LinkRef> links = new HashMap<>();
    for (MetaLink l : model.linksFrom(t.name())) {
      LinkRef ref = linkTarget(l, row);
      if (ref != null) {
        links.putIfAbsent(l.fromColumns().get(0), ref);
      }
    }
    return links;
  }

  /** Cible navigable d'un lien sortant : null si une valeur est nulle ou si la cible n'est pas adressable. */
  LinkRef linkTarget(MetaLink l, Map<String, Object> row) {
    MetaTable target = model.table(l.toTable()).orElse(null);
    if (target == null || target.primaryKey().isEmpty() || !target.primaryKey().equals(l.toColumns())) {
      return null;
    }
    List<Object> values = new ArrayList<>();
    for (String c : l.fromColumns()) {
      Object v = row.get(c);
      if (v == null) {
        return null;
      }
      values.add(v);
    }
    return new LinkRef(l.toTable(), RowId.encode(values));
  }

  static String display(MetaTable t, Map<String, Object> row) {
    List<String> parts = new ArrayList<>();
    for (String c : t.displayColumns()) {
      Object v = json(row.get(c));
      if (v != null) {
        parts.add(v.toString());
      }
    }
    String joined = String.join(" ", parts);
    if (!joined.isBlank()) {
      return joined;
    }
    // Aucune valeur d'affichage : libellé de l'objet + clé, pour que la ligne reste visible et cliquable.
    List<String> key = new ArrayList<>();
    for (String c : t.primaryKey()) {
      Object v = json(row.get(c));
      if (v != null) {
        key.add(v.toString());
      }
    }
    return key.isEmpty() ? t.label() + " (sans clé)" : t.label() + " " + String.join(" ", key);
  }

  static String idOf(MetaTable t, Map<String, Object> row) {
    if (t.primaryKey().isEmpty()) {
      return null;
    }
    List<Object> key = new ArrayList<>();
    for (String c : t.primaryKey()) {
      key.add(row.get(c));
    }
    return RowId.encode(key);
  }
}
