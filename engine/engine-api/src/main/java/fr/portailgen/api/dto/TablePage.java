package fr.portailgen.api.dto;

import java.util.List;

/** Page de liste : les valeurs de chaque ligne sont alignées sur columns. */
public record TablePage(List<ColumnInfo> columns, List<RowSummary> items, int page, int size, long total) {
}
