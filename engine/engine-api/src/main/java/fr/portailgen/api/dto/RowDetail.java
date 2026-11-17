package fr.portailgen.api.dto;

import java.util.List;

public record RowDetail(String table, String tableLabel, String id, String display, List<FieldValue> fields) {
}
