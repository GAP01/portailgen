package fr.portailgen.core.detect;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Convention {@code <PREFIXE>_R_<TABLE>} : la colonne référence la table nommée par le suffixe. */
final class NamingConventionRule {

  private static final String MARKER = "_R_";

  private NamingConventionRule() {
  }

  /** Suffixes candidats, de la première occurrence de {@code _R_} (gauche) à la dernière. */
  static List<String> candidateSuffixes(String columnName) {
    String upper = columnName.toUpperCase(Locale.ROOT);
    List<String> out = new ArrayList<>();
    int i = upper.indexOf(MARKER);
    while (i >= 0) {
      String suffix = upper.substring(i + MARKER.length());
      if (!suffix.isEmpty()) {
        out.add(suffix);
      }
      i = upper.indexOf(MARKER, i + 1);
    }
    return out;
  }
}
