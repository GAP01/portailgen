package fr.portailgen.api.dto;

/** id : pour un PARENT, identifiant de la ligne cible (null si valeur nulle ou cible absente). */
public record Relation(String linkId, String direction, String table, String label, String kind, long count,
    String id) {
}
