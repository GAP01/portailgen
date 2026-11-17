package fr.portailgen.core.model;

import java.util.List;

/** primaryKey vide = table sans clé. */
public record MetaTable(String name, String label, List<MetaColumn> columns,
    List<String> primaryKey, List<String> displayColumns) {
}
