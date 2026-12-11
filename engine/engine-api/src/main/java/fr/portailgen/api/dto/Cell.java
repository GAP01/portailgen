package fr.portailgen.api.dto;

/**
 * Valeur d'une cellule de liste ; text : libellé du code si la valeur est transcodée (sinon null) ; link : cible
 * navigable si la colonne démarre un lien sortant.
 */
public record Cell(Object value, String text, LinkRef link) {
}
