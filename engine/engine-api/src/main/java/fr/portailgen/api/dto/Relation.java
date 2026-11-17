package fr.portailgen.api.dto;

public record Relation(String linkId, String direction, String table, String label, String kind, long count) {
}
