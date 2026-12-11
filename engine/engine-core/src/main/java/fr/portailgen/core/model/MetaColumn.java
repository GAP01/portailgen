package fr.portailgen.core.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.Map;

/** {@code codes} : transcodage valeur → libellé, jamais null (vide si aucun). */
public record MetaColumn(String name, String label, SqlType type, String nativeType,
    Integer length, Integer precision, Integer scale, boolean nullable, boolean hidden,
    Map<String, String> codes) {

  public MetaColumn {
    codes = codes == null ? Map.of() : codes;
  }

  public MetaColumn(String name, String label, SqlType type, String nativeType,
      Integer length, Integer precision, Integer scale, boolean nullable, boolean hidden) {
    this(name, label, type, nativeType, length, precision, scale, nullable, hidden, null);
  }

  /** Libellé du code {@code String.valueOf(value)} (décimaux sans zéros de fin), ou null (valeur nulle ou code inconnu). */
  @JsonIgnore
  public String codeLabel(Object value) {
    if (value == null) {
      return null;
    }
    // 1.00 doit retrouver le code « 1 » : les décimaux sont comparés sans zéros de fin
    String key = value instanceof java.math.BigDecimal b ? b.stripTrailingZeros().toPlainString()
        : String.valueOf(value);
    return codes.get(key);
  }
}
