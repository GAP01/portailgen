package fr.portailgen.api.dto;

/** entryPoint : objet proposé à l'accueil et à la recherche ; count : null si le comptage est indisponible. */
public record ObjectSummary(String name, String label, boolean central, boolean openable, boolean entryPoint, Long count) {
}
