package fr.portailgen.core.model;

public record MetaColumn(String name, String label, SqlType type, String nativeType,
    Integer length, Integer precision, Integer scale, boolean nullable, boolean hidden) {
}
