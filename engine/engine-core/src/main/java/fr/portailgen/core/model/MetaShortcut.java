package fr.portailgen.core.model;

import java.util.List;

/**
 * Raccourci : sur la fiche d'une ligne de {@code table}, liste les lignes de {@code targetTable} atteintes à
 * travers la table intermédiaire {@code via} (liens {@code fromColumn} vers {@code table}, {@code toColumn} vers
 * la cible). {@code viaColumns} : colonnes de {@code via} affichées en plus.
 */
public record MetaShortcut(String id, String table, String via, String fromColumn, String toColumn,
    String targetTable, String label, List<String> viaColumns) {

  public MetaShortcut {
    viaColumns = viaColumns == null ? List.of() : viaColumns;
  }

  public static String idOf(String table, String via, String fromColumn, String toColumn) {
    return table + ">" + via + "(" + fromColumn + "," + toColumn + ")";
  }
}
