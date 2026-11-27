package fr.portailgen.core.model;

import java.util.List;

/**
 * primaryKey vide = table sans clé. listColumns : colonnes de la liste ; searchColumns : colonnes
 * interrogées par la recherche (vide = table exclue) ; badge : pastille optionnelle (peut être null).
 */
public record MetaTable(String name, String label, List<MetaColumn> columns,
    List<String> primaryKey, List<String> displayColumns, List<String> listColumns,
    List<String> searchColumns, MetaBadge badge) {

  public MetaTable {
    listColumns = listColumns == null ? List.of() : listColumns;
    searchColumns = searchColumns == null ? List.of() : searchColumns;
  }

  public MetaTable(String name, String label, List<MetaColumn> columns, List<String> primaryKey,
      List<String> displayColumns) {
    this(name, label, columns, primaryKey, displayColumns, displayColumns, List.of(), null);
  }
}
