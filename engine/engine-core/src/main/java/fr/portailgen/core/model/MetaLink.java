package fr.portailgen.core.model;

import java.util.List;

public record MetaLink(String id, String fromTable, List<String> fromColumns, String toTable,
    List<String> toColumns, LinkKind kind, LinkSource source, double confidence) {

  /** Ex. {@code CONTRAT(ASSURE_R_PERSONNE)->PERSONNE} ; colonnes séparées par une virgule. */
  public static String idOf(String fromTable, List<String> fromColumns, String toTable) {
    return fromTable + "(" + String.join(",", fromColumns) + ")->" + toTable;
  }
}
