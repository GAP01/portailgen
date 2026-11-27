package fr.portailgen.api.dto;

/** Pastille de fiche : text garde le marqueur {value}, que l'interface remplace par la valeur formatée. */
public record BadgeValue(String text, Object value, String type) {
}
