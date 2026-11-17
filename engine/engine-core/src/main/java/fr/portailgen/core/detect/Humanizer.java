package fr.portailgen.core.detect;

import java.util.Locale;

/** Transforme un identifiant technique en libellé lisible. */
public final class Humanizer {

  private Humanizer() {
  }

  /** {@code "DT_EFF_CTR"} donne {@code "Dt eff ctr"}. */
  public static String humanize(String identifier) {
    String s = identifier.replace('_', ' ').trim().toLowerCase(Locale.ROOT);
    if (s.isEmpty()) {
      return s;
    }
    return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
  }
}
