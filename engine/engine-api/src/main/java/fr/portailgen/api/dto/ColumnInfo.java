package fr.portailgen.api.dto;

/** Colonne d'une liste : type = nom du SqlType (STRING, DATE, ...), pour le formatage côté interface. */
public record ColumnInfo(String name, String label, String type) {
}
