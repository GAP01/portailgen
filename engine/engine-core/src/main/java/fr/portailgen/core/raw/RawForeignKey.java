package fr.portailgen.core.raw;

import java.util.List;

/** Clé étrangère ; {@code toColumns} vide = la clé primaire de la table cible. */
public record RawForeignKey(
    String constraintName,
    String fromTable,
    List<String> fromColumns,
    String toTable,
    List<String> toColumns,
    boolean onDeleteCascade) {}
