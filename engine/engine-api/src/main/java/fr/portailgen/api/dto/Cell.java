package fr.portailgen.api.dto;

/** Valeur d'une cellule de liste ; link : cible navigable si la colonne démarre un lien sortant. */
public record Cell(Object value, LinkRef link) {
}
