package fr.portailgen.core.raw;

import java.util.List;

/** Schéma brut issu d'une lecture de DDL, avant détection. */
public record RawSchema(
    List<RawTable> tables, List<RawForeignKey> foreignKeys, List<String> warnings) {}
