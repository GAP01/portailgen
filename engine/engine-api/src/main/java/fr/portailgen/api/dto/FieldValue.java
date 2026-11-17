package fr.portailgen.api.dto;

public record FieldValue(String name, String label, String type, Object value, LinkRef link) {
}
