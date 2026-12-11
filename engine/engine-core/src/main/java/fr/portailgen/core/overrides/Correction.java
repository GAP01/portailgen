package fr.portailgen.core.overrides;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import fr.portailgen.core.overrides.Overrides.ColumnOverride;
import fr.portailgen.core.overrides.Overrides.TableOverride;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Correction unitaire appliquée à un {@link Overrides} (immuable : retourne une nouvelle valeur). */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
    @JsonSubTypes.Type(value = Correction.EntryPoint.class, name = "entryPoint"),
    @JsonSubTypes.Type(value = Correction.TableLabel.class, name = "tableLabel"),
    @JsonSubTypes.Type(value = Correction.ColumnLabel.class, name = "columnLabel"),
    @JsonSubTypes.Type(value = Correction.ColumnHidden.class, name = "columnHidden"),
    @JsonSubTypes.Type(value = Correction.ColumnCodes.class, name = "columnCodes"),
    @JsonSubTypes.Type(value = Correction.OpenColumns.class, name = "openColumns")})
public sealed interface Correction {

  Overrides applyTo(Overrides o);

  /** {@code position} null : ajout en fin ; sinon insertion à cet index (borné). */
  record EntryPoint(String table, boolean active, Integer position) implements Correction {
    @Override
    public Overrides applyTo(Overrides o) {
      List<String> list = new ArrayList<>(o.entryPoints() == null ? List.of() : o.entryPoints());
      if (!active) {
        list.remove(table);
      } else {
        boolean present = list.contains(table);
        if (position != null) {
          list.remove(table);
          list.add(Math.max(0, Math.min(position, list.size())), table);
        } else if (!present) {
          list.add(table);
        }
      }
      return new Overrides(o.centralTable(), o.tables(), o.links(), o.extraLinks(), o.removedLinks(),
          o.shortcuts(), list.isEmpty() ? null : list);
    }
  }

  record TableLabel(String table, String label) implements Correction {
    @Override
    public Overrides applyTo(Overrides o) {
      return Helper.table(o, table, t -> new TableOverride(Helper.label(label), t.displayColumns(), t.columns(),
          t.listColumns(), t.searchColumns(), t.badge(), t.seed()));
    }
  }

  record ColumnLabel(String table, String column, String label) implements Correction {
    @Override
    public Overrides applyTo(Overrides o) {
      return Helper.column(o, table, column, c -> new ColumnOverride(Helper.label(label), c.hidden(), c.fake(),
          c.fakeValues(), c.codes()));
    }
  }

  record ColumnHidden(String table, String column, boolean hidden) implements Correction {
    @Override
    public Overrides applyTo(Overrides o) {
      return Helper.column(o, table, column, c -> new ColumnOverride(c.label(), hidden ? Boolean.TRUE : null,
          c.fake(), c.fakeValues(), c.codes()));
    }
  }

  /** Remplace les codes de la colonne ; null ou vide les supprime. */
  record ColumnCodes(String table, String column, Map<String, String> codes) implements Correction {
    @Override
    public Overrides applyTo(Overrides o) {
      Map<String, String> next = codes == null || codes.isEmpty() ? null : new LinkedHashMap<>(codes);
      return Helper.column(o, table, column, c -> new ColumnOverride(c.label(), c.hidden(), c.fake(),
          c.fakeValues(), next));
    }
  }

  /** Colonnes d'ouverture ({@code displayColumns}) ; null ou vide les supprime. */
  record OpenColumns(String table, List<String> columns) implements Correction {
    @Override
    public Overrides applyTo(Overrides o) {
      List<String> next = columns == null || columns.isEmpty() ? null : List.copyOf(columns);
      return Helper.table(o, table, t -> new TableOverride(t.label(), next, t.columns(), t.listColumns(),
          t.searchColumns(), t.badge(), t.seed()));
    }
  }

  /** Utilitaires communs (non exposés comme correction). */
  final class Helper {
    private Helper() {
    }

    static String label(String s) {
      return s == null || s.isBlank() ? null : s.strip();
    }

    static boolean isEmpty(ColumnOverride c) {
      return c.label() == null && c.hidden() == null && c.fake() == null
          && (c.fakeValues() == null || c.fakeValues().isEmpty()) && (c.codes() == null || c.codes().isEmpty());
    }

    static boolean isEmpty(TableOverride t) {
      return t.label() == null && t.displayColumns() == null && t.columns().isEmpty() && t.listColumns() == null
          && t.searchColumns() == null && t.badge() == null && t.seed() == null;
    }

    static Overrides table(Overrides o, String table, java.util.function.UnaryOperator<TableOverride> f) {
      Map<String, TableOverride> tables = new LinkedHashMap<>(o.tables());
      TableOverride cur = tables.getOrDefault(table, new TableOverride(null, null, null, null, null, null, null));
      TableOverride next = f.apply(cur);
      if (isEmpty(next)) {
        tables.remove(table);
      } else {
        tables.put(table, next);
      }
      return with(o, tables);
    }

    static Overrides column(Overrides o, String table, String column,
        java.util.function.UnaryOperator<ColumnOverride> f) {
      return table(o, table, t -> {
        Map<String, ColumnOverride> cols = new LinkedHashMap<>(t.columns());
        ColumnOverride next = f.apply(cols.getOrDefault(column, new ColumnOverride(null, null, null, null, null)));
        if (isEmpty(next)) {
          cols.remove(column);
        } else {
          cols.put(column, next);
        }
        return new TableOverride(t.label(), t.displayColumns(), cols, t.listColumns(), t.searchColumns(),
            t.badge(), t.seed());
      });
    }

    private static Overrides with(Overrides o, Map<String, TableOverride> tables) {
      return new Overrides(o.centralTable(), tables, o.links(), o.extraLinks(), o.removedLinks(), o.shortcuts(),
          o.entryPoints());
    }
  }
}
