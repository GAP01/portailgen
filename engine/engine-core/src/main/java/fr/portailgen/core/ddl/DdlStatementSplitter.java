package fr.portailgen.core.ddl;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Découpe un script SQL*Plus / SQL Developer en instructions : sur {@code ;} hors chaînes et
 * commentaires, et sur une ligne ne contenant que {@code /}. Les commentaires sont retirés ; les
 * commandes SQL*Plus {@code PROMPT}, {@code SET}, {@code SPOOL}, {@code REM} sont ignorées
 * silencieusement.
 */
final class DdlStatementSplitter {

  private static final Pattern SQLPLUS =
      Pattern.compile(
          "(?i)^(?:(?:PROMPT|SET|SPOOL|REM|REMARK|WHENEVER|DEFINE|UNDEFINE|EXIT|QUIT|CONNECT|CONN|ACCEPT)(?:\\s.*)?|@.*)$");

  /** Blocs PL/SQL : les ; internes ne terminent pas l'instruction, seul le / le fait. */
  private static final Pattern PLSQL =
      Pattern.compile(
          "(?is)^(?:DECLARE\\b|BEGIN\\b|CREATE\\s+(?:OR\\s+REPLACE\\s+)?(?:(?:NON)?EDITIONABLE\\s+)?(?:TRIGGER|PROCEDURE|FUNCTION|PACKAGE|TYPE)\\b).*");

  private DdlStatementSplitter() {}

  static List<String> split(String script) {
    List<String> out = new ArrayList<>();
    StringBuilder buf = new StringBuilder();
    int n = script.length();
    int i = 0;
    boolean lineStart = true;
    while (i < n) {
      char c = script.charAt(i);
      if (lineStart) {
        int eol = script.indexOf('\n', i);
        if (eol < 0) {
          eol = n;
        }
        String line = script.substring(i, eol).strip();
        if (line.equals("/")) {
          flush(buf, out);
          i = eol + 1;
          continue;
        }
        if (buf.toString().isBlank() && SQLPLUS.matcher(line).matches()) {
          i = eol + 1;
          continue;
        }
        lineStart = false;
      }
      if (c == '\n') {
        buf.append(c);
        lineStart = true;
        i++;
      } else if (c == '-' && i + 1 < n && script.charAt(i + 1) == '-') {
        int eol = script.indexOf('\n', i);
        i = eol < 0 ? n : eol;
      } else if (c == '/' && i + 1 < n && script.charAt(i + 1) == '*') {
        int end = script.indexOf("*/", i + 2);
        i = end < 0 ? n : end + 2;
        buf.append(' ');
      } else if (c == '\'' || c == '"') {
        int j = i + 1;
        while (j < n) {
          if (script.charAt(j) == c) {
            if (j + 1 < n && script.charAt(j + 1) == c) {
              j += 2; // quote doublée : reste dans la chaîne
              continue;
            }
            break;
          }
          j++;
        }
        int end = Math.min(j + 1, n);
        buf.append(script, i, end);
        i = end;
      } else if (c == ';') {
        if (PLSQL.matcher(buf.toString().stripLeading()).matches()) {
          buf.append(c);
          i++;
          continue;
        }
        flush(buf, out);
        i++;
      } else {
        buf.append(c);
        i++;
      }
    }
    flush(buf, out);
    return out;
  }

  private static void flush(StringBuilder buf, List<String> out) {
    String s = buf.toString().strip();
    if (!s.isEmpty()) {
      out.add(s);
    }
    buf.setLength(0);
  }
}
