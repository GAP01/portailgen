package fr.portailgen.api.dto;

/**
 * Colonne d'une liste : type = nom du SqlType (STRING, DATE, ...), pour le formatage côté interface ; opens : la cellule
 * ouvre la fiche de la ligne.
 */
public record ColumnInfo(String name, String label, String type, boolean opens) {
}
