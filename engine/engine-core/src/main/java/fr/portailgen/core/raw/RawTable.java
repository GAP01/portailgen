package fr.portailgen.core.raw;

import java.util.List;

/** Table lue dans le DDL ; {@code schema} est null si le DDL ne le précise pas. */
public record RawTable(
    String schema, String name, List<RawColumn> columns, List<String> primaryKey, String comment) {}
