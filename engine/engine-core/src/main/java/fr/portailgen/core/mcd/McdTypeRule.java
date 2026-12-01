package fr.portailgen.core.mcd;

/** Déduit le type d'une colonne du MCD NatStar à partir de son nom (convention de nommage). */
public final class McdTypeRule {

  private static final String LETTERS = "VCDIFE";

  private McdTypeRule() {}

  /**
   * Lettre de type ({@code V|C|D|I|F|E}) d'un nom de colonne, ou {@code null} si la convention ne
   * s'applique pas. On retire le trigramme (3 caractères, plus un {@code _} éventuel), puis un
   * {@code R} ou {@code M} qui précède une lettre de type ; la première lettre donne le type.
   */
  public static String typeLetter(String column) {
    if (column == null || column.length() <= 3) {
      return null;
    }
    String rest = column.substring(3);
    if (rest.startsWith("_")) {
      rest = rest.substring(1);
    }
    if (rest.length() >= 2 && (rest.charAt(0) == 'R' || rest.charAt(0) == 'M')
        && LETTERS.indexOf(rest.charAt(1)) >= 0) {
      rest = rest.substring(1);
    }
    if (rest.isEmpty() || LETTERS.indexOf(rest.charAt(0)) < 0) {
      return null;
    }
    return rest.substring(0, 1);
  }
}
