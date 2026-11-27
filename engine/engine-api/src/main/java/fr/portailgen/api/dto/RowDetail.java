package fr.portailgen.api.dto;

import java.util.List;

/** badge : null si la table n'en définit pas ou si la valeur est nulle. */
public record RowDetail(String table, String tableLabel, String id, String display, List<FieldValue> fields,
    BadgeValue badge) {
}
