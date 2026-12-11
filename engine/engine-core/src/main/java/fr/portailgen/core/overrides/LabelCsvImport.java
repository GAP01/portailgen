package fr.portailgen.core.overrides;

import fr.portailgen.core.overrides.Correction.ColumnCodes;
import fr.portailgen.core.overrides.Correction.ColumnLabel;
import fr.portailgen.core.overrides.Correction.TableLabel;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Import de libellés depuis un CSV : en-têtes {@code table}, {@code colonne}, {@code libellé} [, {@code code}].
 * Ne fait qu'analyser ; la fusion avec les codes existants est faite par l'appelant.
 */
public final class LabelCsvImport {

  public record Result(List<Correction> corrections, List<String> rejected) {
  }

  private LabelCsvImport() {
  }

  public static Result read(Reader in) {
    List<Correction> out = new ArrayList<>();
    List<String> rejected = new ArrayList<>();
    Map<String, Integer> codesIndex = new HashMap<>();
    try (BufferedReader br = new BufferedReader(in)) {
      String header = br.readLine();
      if (header == null) {
        return new Result(out, rejected);
      }
      if (header.startsWith("\uFEFF")) {
        header = header.substring(1);
      }
      char sep = header.contains(";") ? ';' : ',';
      List<String> names = split(header, sep).stream().map(LabelCsvImport::norm).toList();
      int iTable = names.indexOf("table");
      int iCol = names.indexOf("colonne");
      int iLabel = names.indexOf("libelle");
      int iCode = names.indexOf("code");
      if (iTable < 0 || iCol < 0 || iLabel < 0) {
        throw new IllegalArgumentException("En-tête invalide : colonnes attendues table, colonne, libellé [, code]");
      }
      int needed = Math.max(Math.max(iTable, iCol), Math.max(iLabel, iCode)) + 1;
      String line;
      int n = 1;
      while ((line = br.readLine()) != null) {
        n++;
        if (line.isBlank()) {
          continue;
        }
        List<String> f = split(line, sep);
        if (f.size() < needed) {
          rejected.add("Ligne " + n + " : " + f.size() + " champ(s) au lieu de " + needed);
          continue;
        }
        String table = f.get(iTable).strip();
        String col = f.get(iCol).strip();
        String label = f.get(iLabel).strip();
        String code = iCode < 0 ? "" : f.get(iCode).strip();
        if (table.isEmpty() || label.isEmpty()) {
          rejected.add("Ligne " + n + " : table ou libellé vide");
        } else if (col.isEmpty()) {
          out.add(new TableLabel(table, label));
        } else if (code.isEmpty()) {
          out.add(new ColumnLabel(table, col, label));
        } else {
          String key = table + "\u0000" + col;
          Integer idx = codesIndex.get(key);
          Map<String, String> codes = new LinkedHashMap<>();
          if (idx != null) {
            codes.putAll(((ColumnCodes) out.get(idx)).codes());
            codes.put(code, label);
            out.set(idx, new ColumnCodes(table, col, codes));
          } else {
            codes.put(code, label);
            codesIndex.put(key, out.size());
            out.add(new ColumnCodes(table, col, codes));
          }
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return new Result(out, rejected);
  }

  private static String norm(String s) {
    String d = Normalizer.normalize(s.strip(), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    return d.toLowerCase(Locale.ROOT);
  }

  /** Découpe une ligne ; champs entre guillemets acceptés (guillemet doublé = guillemet littéral). */
  private static List<String> split(String line, char sep) {
    List<String> fields = new ArrayList<>();
    StringBuilder sb = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (quoted) {
        if (c == '"') {
          if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
            sb.append('"');
            i++;
          } else {
            quoted = false;
          }
        } else {
          sb.append(c);
        }
      } else if (c == '"') {
        quoted = true;
      } else if (c == sep) {
        fields.add(sb.toString());
        sb.setLength(0);
      } else {
        sb.append(c);
      }
    }
    fields.add(sb.toString());
    return fields;
  }
}
