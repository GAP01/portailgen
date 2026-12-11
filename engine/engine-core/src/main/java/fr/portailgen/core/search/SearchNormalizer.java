package fr.portailgen.core.search;

import java.util.Locale;

/** Normalisation de recherche (casse et accents), identique en Java et en SQL. */
public final class SearchNormalizer {

  public static final String FROM = "ÀÂÄÉÈÊËÎÏÔÖÙÛÜÇàâäéèêëîïôöùûüç";
  public static final String TO = "AAAEEEEIIOOUUUCaaaeeeeiioouuuc";

  private static final char BACKSLASH = (char) 92;

  private SearchNormalizer() {
  }

  /** Équivalent Java de {@link #sqlExpr}. */
  public static String normalize(String s) {
    StringBuilder sb = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      int k = FROM.indexOf(c);
      sb.append(k >= 0 ? TO.charAt(k) : c);
    }
    return sb.toString().toLowerCase(Locale.ROOT);
  }

  /** Expression SQL : {@code lower(translate(<col>, FROM, TO))} ; la colonne est déjà quotée. */
  public static String sqlExpr(String quotedColumn) {
    return "lower(translate(" + quotedColumn + ", '" + FROM + "', '" + TO + "'))";
  }

  /** Échappe le caractère d'échappement, % et _ pour un LIKE ... ESCAPE (backslash). */
  public static String escapeLike(String s) {
    StringBuilder sb = new StringBuilder(s.length() + 4);
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == BACKSLASH || c == '%' || c == '_') {
        sb.append(BACKSLASH);
      }
      sb.append(c);
    }
    return sb.toString();
  }
}
