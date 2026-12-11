package fr.portailgen.api.dto;

import java.util.List;

/** values : une cellule par colonne de la liste, dans l'ordre de TablePage.columns. */
public record RowSummary(String id, String display, List<Cell> values) {
}
