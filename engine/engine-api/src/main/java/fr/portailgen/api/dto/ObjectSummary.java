package fr.portailgen.api.dto;

public record ObjectSummary(String name, String label, boolean central, boolean openable, long count) {
}
