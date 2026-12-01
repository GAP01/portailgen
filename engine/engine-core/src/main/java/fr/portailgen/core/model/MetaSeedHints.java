package fr.portailgen.core.model;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Indications de génération des données de démonstration, par table. */
public record MetaSeedHints(Map<String, TableSeed> tables) {

  /** Valeurs admises pour {@code fake}. */
  public static final List<String> FAKES = List.of("nom", "prenom", "ville", "codePostal", "adresse",
      "telephone", "email", "iban", "montant", "dateNaissance", "datePassee", "dateDeces", "code");

  public MetaSeedHints {
    tables = tables == null ? Map.of() : tables;
  }

  public static MetaSeedHints empty() {
    return new MetaSeedHints(Map.of());
  }

  /** Types de colonne compatibles avec une valeur de {@code fake}. */
  public static Set<SqlType> compatibleTypes(String fake) {
    return switch (fake) {
      case "montant" -> Set.of(SqlType.DECIMAL, SqlType.INTEGER);
      case "dateNaissance", "datePassee", "dateDeces" -> Set.of(SqlType.DATE, SqlType.TIMESTAMP);
      case "code" -> Set.of(SqlType.STRING, SqlType.INTEGER);
      default -> Set.of(SqlType.STRING, SqlType.TEXT);
    };
  }

  public record TableSeed(String mainParent, Integer minPerParent, Map<String, ColumnFake> columns) {
    public TableSeed {
      columns = columns == null ? Map.of() : columns;
    }
  }

  public record ColumnFake(String fake, List<String> values) {
    public ColumnFake {
      values = values == null ? List.of() : values;
    }
  }
}
