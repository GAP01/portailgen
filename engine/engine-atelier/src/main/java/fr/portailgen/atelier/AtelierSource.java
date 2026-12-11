package fr.portailgen.atelier;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Source analysée par l'atelier, retenue dans {@code atelier.json} : {@code type} ∈ {@code ddl|mcd|jdbc} ;
 * {@code path} (ddl, mcd) est relatif à la racine du dépôt ; une base est désignée par URL, utilisateur et schéma.
 * Le mot de passe n'en fait jamais partie : il est redemandé à chaque analyse.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AtelierSource(String type, String path, String jdbcUrl, String user, String schema) {

  /** Vrai pour une source fichier (DDL ou MCD), analysable sans mot de passe. */
  boolean isFile() {
    return "ddl".equals(type) || "mcd".equals(type);
  }
}
