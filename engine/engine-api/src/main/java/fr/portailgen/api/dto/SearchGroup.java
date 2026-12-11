package fr.portailgen.api.dto;

import java.util.List;

/**
 * Résultats de recherche d'un objet ; incomplete : l'interrogation a échoué ou dépassé le délai (total et items non
 * fiables).
 */
public record SearchGroup(String table, String label, long total, boolean incomplete, List<ColumnInfo> columns,
    List<RowSummary> items) {
}
