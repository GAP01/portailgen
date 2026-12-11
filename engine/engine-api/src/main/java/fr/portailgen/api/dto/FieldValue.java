package fr.portailgen.api.dto;

/** text : libellé du code si la valeur est transcodée (sinon null) ; value reste la valeur brute. */
public record FieldValue(String name, String label, String type, Object value, String text, LinkRef link) {
}
