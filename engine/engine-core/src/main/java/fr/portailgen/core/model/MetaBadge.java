package fr.portailgen.core.model;

/** Pastille affichée en tête de fiche quand la colonne est renseignée ; {@code text} contient {@code {value}}. */
public record MetaBadge(String column, String text) {
}
