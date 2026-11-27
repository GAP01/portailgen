package fr.portailgen.api.dto;

/** count : null si le comptage est indisponible. */
public record ObjectSummary(String name, String label, boolean central, boolean openable, Long count) {
}
