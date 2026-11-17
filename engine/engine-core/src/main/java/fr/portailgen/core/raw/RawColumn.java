package fr.portailgen.core.raw;

/** Colonne telle que lue dans le DDL (noms canoniques Oracle). */
public record RawColumn(
    String name,
    String nativeType,
    Integer length,
    Integer precision,
    Integer scale,
    boolean nullable,
    String comment) {}
