package fr.portailgen.core.ddl;

import fr.portailgen.core.raw.RawColumn;
import fr.portailgen.core.raw.RawForeignKey;
import fr.portailgen.core.raw.RawSchema;
import fr.portailgen.core.raw.RawTable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.ReferentialAction;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.alter.Alter;
import net.sf.jsqlparser.statement.alter.AlterExpression;
import net.sf.jsqlparser.statement.create.table.ColDataType;
import net.sf.jsqlparser.statement.create.table.ColumnDefinition;
import net.sf.jsqlparser.statement.create.table.CreateTable;
import net.sf.jsqlparser.statement.create.table.ForeignKeyIndex;
import net.sf.jsqlparser.statement.create.table.Index;

/**
 * Lit des scripts DDL Oracle (CREATE TABLE, ALTER TABLE ... ADD PRIMARY/FOREIGN KEY, COMMENT ON)
 * en un {@link RawSchema}. Tout ce qui n'est pas géré est ignoré avec un avertissement : la lecture
 * ne s'arrête jamais sur une instruction.
 */
public final class OracleDdlReader {

  private static final String ID = "(?:\"(?:[^\"]|\"\")*\"|[\\w$#]+)";
  private static final String QNAME = ID + "(?:\\s*\\.\\s*" + ID + ")*";
  private static final Pattern CREATE_TABLE =
      Pattern.compile("(?is)^CREATE\\s+(?:GLOBAL\\s+TEMPORARY\\s+)?TABLE\\s+(" + QNAME + ").*");
  private static final Pattern ALTER_TABLE = Pattern.compile("(?is)^ALTER\\s+TABLE\\s+(" + QNAME + ").*");
  private static final Pattern COMMENT_ON =
      Pattern.compile("(?is)^COMMENT\\s+ON\\s+(TABLE|COLUMN)\\s+(" + QNAME + ")\\s+IS\\s+'((?:[^']|'')*)'\\s*$");
  private static final Pattern INLINE_REF =
      Pattern.compile(
          "(?is)REFERENCES\\s+(" + QNAME + ")\\s*(?:\\(([^)]*)\\))?(.*)");
  private static final Pattern USING_INDEX =
      Pattern.compile("(?i)\\bUSING\\s+INDEX\\b(?:[^,()\"']|\"[^\"]*\"|\\([^()]*\\))*");
  private static final Pattern CONSTRAINT_STATE =
      Pattern.compile("(?i)\\b(?:ENABLE|DISABLE|VALIDATE|NOVALIDATE|RELY|NORELY)\\b");
  private static final Pattern QUOTED_OR_PLAIN = Pattern.compile("\"[^\"]*\"|'(?:[^']|'')*'|[^\"']+");
  private static final Pattern TYPE = Pattern.compile("(?s)^\\s*([A-Za-z][\\w ]*?)\\s*(?:\\((.*)\\))?\\s*$");
  /** Valeur de remplacement de « * » pour que JSQLParser accepte NUMBER(*,0). */
  private static final int STAR = 99999;

  private static final Pattern COL_ITEM = Pattern.compile("(?s)^(" + ID + ")\\s*(.*)$");
  private static final Pattern COL_TYPE =
      Pattern.compile(
          "(?is)^([A-Za-z][\\w$]*(?:\\s*\\([^()]*\\))?(?:\\s+WITH(?:\\s+LOCAL)?\\s+TIME\\s+ZONE)?)(?:\\s|$).*");
  private static final Pattern NOT_NULL = Pattern.compile("(?i)\\bNOT\\s+NULL\\b");
  private static final Pattern PK_INLINE = Pattern.compile("(?i)\\bPRIMARY\\s+KEY\\b");
  private static final Pattern REF_INLINE =
      Pattern.compile("(?is)\\bREFERENCES\\s+" + QNAME + "\\s*(?:\\([^)]*\\))?(?:\\s+ON\\s+DELETE\\s+CASCADE)?");
  private static final Pattern DROPPED_CONSTRAINT =
      Pattern.compile("(?is)^(?:CHECK|UNIQUE)\\b.*|^CONSTRAINT\\s+" + ID + "\\s+(?:CHECK|UNIQUE)\\b.*");
  private static final Pattern CHAR_TYPES = Pattern.compile("(?i)N?VAR(?:CHAR2?)|N?CHAR|RAW|UROWID");

  /** Lit un fichier .sql, ou tous les *.sql d'un répertoire triés par nom. */
  public RawSchema read(Path fileOrDirectory) {
    List<Path> files = new ArrayList<>();
    try {
      if (Files.isDirectory(fileOrDirectory)) {
        try (Stream<Path> s = Files.list(fileOrDirectory)) {
          s.filter(Files::isRegularFile)
              .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".sql"))
              .sorted()
              .forEach(files::add);
        }
      } else {
        files.add(fileOrDirectory);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<String> statements = new ArrayList<>();
    for (Path f : files) {
      statements.addAll(DdlStatementSplitter.split(readText(f)));
    }
    return new Run().process(statements);
  }

  private static String readText(Path f) {
    try {
      byte[] bytes = Files.readAllBytes(f);
      String s;
      try {
        s = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
      } catch (CharacterCodingException e) {
        s = new String(bytes, StandardCharsets.ISO_8859_1); // exports Windows-1252 fréquents
      }
      return s.startsWith("﻿") ? s.substring(1) : s;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // ---------------------------------------------------------------- état d'une lecture

  private static final class TableBuilder {
    String schema;
    String name;
    List<RawColumn> columns = new ArrayList<>();
    List<String> primaryKey = new ArrayList<>();
    String comment;
  }

  private static final class Run {
    final Map<String, TableBuilder> tables = new LinkedHashMap<>();
    final List<RawForeignKey> fks = new ArrayList<>();
    final List<String> warnings = new ArrayList<>();

    RawSchema process(List<String> statements) {
      List<String> later = new ArrayList<>(); // ALTER et COMMENT, après tous les CREATE
      for (String st : statements) {
        if (CREATE_TABLE.matcher(st).matches()) {
          createTable(st);
        } else if (ALTER_TABLE.matcher(st).matches() || COMMENT_ON.matcher(st).matches()) {
          later.add(st);
        } else if (st.regionMatches(true, 0, "COMMENT", 0, 7)) {
          later.add(st); // COMMENT ON non reconnu : avertissement plus tard
        } else {
          warnings.add("Instruction ignorée (non gérée) : " + kind(st));
        }
      }
      for (String st : later) {
        Matcher m;
        if ((m = ALTER_TABLE.matcher(st)).matches()) {
          alterTable(st, m.group(1));
        } else if ((m = COMMENT_ON.matcher(st)).matches()) {
          comment(m.group(1), m.group(2), m.group(3));
        } else {
          warnings.add("Instruction ignorée (COMMENT non géré) : " + abbreviate(st));
        }
      }
      List<RawTable> out = new ArrayList<>();
      for (TableBuilder b : tables.values()) {
        List<RawColumn> cols = new ArrayList<>();
        for (RawColumn c : b.columns) {
          boolean inPk = b.primaryKey.contains(c.name());
          cols.add(
              new RawColumn(c.name(), c.nativeType(), c.length(), c.precision(), c.scale(),
                  c.nullable() && !inPk, c.comment()));
        }
        out.add(new RawTable(b.schema, b.name, List.copyOf(cols), List.copyOf(b.primaryKey), b.comment));
      }
      return new RawSchema(List.copyOf(out), List.copyOf(fks), List.copyOf(warnings));
    }

    // ------------------------------------------------------------------ CREATE TABLE

    void createTable(String st) {
      Matcher hm = CREATE_TABLE.matcher(st);
      hm.matches();
      String[] qn = splitQualified(hm.group(1));
      String display = qn[1];
      CreateTable ct = parseCreate(st);
      if (ct == null) {
        warnings.add("CREATE TABLE " + display + " illisible : table ignorée");
        return;
      }
      TableBuilder b = new TableBuilder();
      b.schema = qn[0];
      b.name = qn[1];
      if (tables.containsKey(b.name)) {
        warnings.add("Table " + b.name + " déclarée plusieurs fois : la première est conservée");
        return;
      }
      List<ColumnDefinition> defs = ct.getColumnDefinitions();
      if (defs == null) {
        warnings.add("CREATE TABLE " + display + " sans colonnes : table ignorée");
        return;
      }
      for (ColumnDefinition cd : defs) {
        String col = normalize(cd.getColumnName());
        List<String> specs = cd.getColumnSpecs() == null ? List.of() : cd.getColumnSpecs();
        boolean notNull = containsSeq(specs, "NOT", "NULL");
        boolean pk = containsSeq(specs, "PRIMARY", "KEY");
        b.columns.add(buildColumn(col, cd.getColDataType(), !notNull && !pk));
        if (pk) {
          b.primaryKey.add(col);
        }
        for (String spec : specs) {
          Matcher rm = INLINE_REF.matcher(spec);
          if (rm.matches()) {
            String[] target = splitQualified(rm.group(1));
            fks.add(
                new RawForeignKey(
                    constraintNameIn(specs, "FK_" + b.name + "_" + col),
                    b.name, List.of(col), target[1], identList(rm.group(2)),
                    CASCADE.matcher(rm.group(3)).find()));
          }
        }
      }
      if (ct.getIndexes() != null) {
        for (Index ix : ct.getIndexes()) {
          applyConstraint(b.name, b, ix);
        }
      }
      tables.put(b.name, b);
    }

    CreateTable parseCreate(String st) {
      String body = st;
      String stripped = stripAfterColumnList(st);
      String cleaned = stripConstraintNoise(stripped);
      String rebuilt = rebuildSanitized(cleaned);
      for (String candidate : new String[] {body, stripped, cleaned, rebuilt}) {
        if (candidate == null) {
          continue;
        }
        try {
          Statement s = CCJSqlParserUtil.parse(candidate);
          if (s instanceof CreateTable ct) {
            return ct;
          }
        } catch (Exception | StackOverflowError e) {
          // on essaie la variante suivante
        }
      }
      return null;
    }

    // ------------------------------------------------------------------ ALTER TABLE

    void alterTable(String st, String rawName) {
      String[] qn = splitQualified(rawName);
      TableBuilder b = tables.get(qn[1]);
      Statement s = null;
      for (String candidate : new String[] {st, stripConstraintNoise(st)}) {
        try {
          s = CCJSqlParserUtil.parse(candidate);
          break;
        } catch (Exception | StackOverflowError e) {
          s = null;
        }
      }
      if (!(s instanceof Alter alter) || alter.getAlterExpressions() == null) {
        warnings.add("ALTER TABLE " + qn[1] + " illisible : instruction ignorée");
        return;
      }
      if (b == null) {
        warnings.add("ALTER TABLE " + qn[1] + " : table inconnue, instruction ignorée");
        return;
      }
      for (AlterExpression e : alter.getAlterExpressions()) {
        Index ix = e.getIndex();
        String type = ix == null || ix.getType() == null ? "" : ix.getType().toUpperCase(Locale.ROOT);
        if (e.getOperation() != null
            && e.getOperation().name().equals("ADD")
            && (type.equals("PRIMARY KEY") || type.equals("FOREIGN KEY"))) {
          applyConstraint(b.name, b, ix);
        } else {
          warnings.add("ALTER TABLE " + qn[1] + " : clause non gérée ignorée");
        }
      }
    }

    void applyConstraint(String tableName, TableBuilder b, Index ix) {
      String type = ix.getType() == null ? "" : ix.getType().toUpperCase(Locale.ROOT);
      List<String> cols = normalizeAll(ix.getColumnsNames());
      if (type.equals("PRIMARY KEY")) {
        b.primaryKey.clear();
        b.primaryKey.addAll(cols);
      } else if (type.equals("FOREIGN KEY") && ix instanceof ForeignKeyIndex fk) {
        Table target = fk.getTable();
        if (target == null) {
          warnings.add("Clé étrangère de " + tableName + " sans table cible : ignorée");
          return;
        }
        ReferentialAction del = fk.getReferentialAction(ReferentialAction.Type.DELETE);
        boolean cascade = del != null && del.getAction() == ReferentialAction.Action.CASCADE;
        String name = fk.getName() == null ? "FK_" + tableName + "_" + String.join("_", cols) : normalize(fk.getName());
        fks.add(new RawForeignKey(name, tableName, cols, normalize(target.getName()),
            normalizeAll(fk.getReferencedColumnNames()), cascade));
      }
      // UNIQUE, CHECK... : sans effet sur le schéma brut
    }

    // ------------------------------------------------------------------ COMMENT ON

    void comment(String kind, String target, String rawText) {
      String text = rawText.replace("''", "'");
      String[] parts = splitAll(target);
      if (kind.equalsIgnoreCase("TABLE")) {
        TableBuilder b = tables.get(parts[parts.length - 1]);
        if (b == null) {
          warnings.add("COMMENT ON TABLE " + parts[parts.length - 1] + " : table inconnue, ignoré");
        } else {
          b.comment = text.isEmpty() ? null : text;
        }
        return;
      }
      if (parts.length < 2) {
        warnings.add("COMMENT ON COLUMN " + target + " : nom incomplet, ignoré");
        return;
      }
      String col = parts[parts.length - 1];
      String tab = parts[parts.length - 2];
      TableBuilder b = tables.get(tab);
      if (b == null) {
        warnings.add("COMMENT ON COLUMN " + tab + "." + col + " : table inconnue, ignoré");
        return;
      }
      for (int i = 0; i < b.columns.size(); i++) {
        RawColumn c = b.columns.get(i);
        if (c.name().equals(col)) {
          b.columns.set(i,
              new RawColumn(c.name(), c.nativeType(), c.length(), c.precision(), c.scale(), c.nullable(),
                  text.isEmpty() ? null : text));
          return;
        }
      }
      warnings.add("COMMENT ON COLUMN " + tab + "." + col + " : colonne inconnue, ignoré");
    }

    // ------------------------------------------------------------------ helpers

    private static final Pattern CASCADE = Pattern.compile("(?i)ON\\s+DELETE\\s+CASCADE");

    RawColumn buildColumn(String name, ColDataType dt, boolean nullable) {
      String text = dt.getDataType() == null ? "" : dt.getDataType();
      if (dt.getArgumentsStringList() != null && !dt.getArgumentsStringList().isEmpty()) {
        text += "(" + String.join(",", dt.getArgumentsStringList()) + ")";
      }
      Matcher m = TYPE.matcher(text);
      String type = text.strip().toUpperCase(Locale.ROOT);
      String args = null;
      if (m.matches()) {
        type = m.group(1).strip().toUpperCase(Locale.ROOT);
        if (type.equals("RAW_")) {
          type = "RAW";
        }
        args = m.group(2);
      }
      Integer length = null;
      Integer precision = null;
      Integer scale = null;
      if (args != null) {
        List<Integer> n = new ArrayList<>(); // null = « * » (non précisé)
        for (String tok : args.split(",")) {
          Matcher d = Pattern.compile("^(\\d+)").matcher(tok.strip());
          Integer v = d.find() ? Integer.valueOf(d.group(1)) : null;
          n.add(v != null && v == STAR ? null : v);
        }
        if (CHAR_TYPES.matcher(type).matches()) {
          length = n.isEmpty() ? null : n.get(0);
        } else if (type.equals("NUMBER") || type.equals("NUMERIC") || type.equals("DECIMAL") || type.equals("FLOAT")) {
          precision = n.isEmpty() ? null : n.get(0);
          scale = n.size() > 1 ? n.get(1) : null;
        }
      }
      return new RawColumn(name, type, length, precision, scale, nullable, null);
    }

    static boolean containsSeq(List<String> specs, String a, String b) {
      for (int i = 0; i + 1 < specs.size(); i++) {
        if (specs.get(i).equalsIgnoreCase(a) && specs.get(i + 1).equalsIgnoreCase(b)) {
          return true;
        }
      }
      return false;
    }

    static String constraintNameIn(List<String> specs, String fallback) {
      for (int i = 0; i + 1 < specs.size(); i++) {
        if (specs.get(i).equalsIgnoreCase("CONSTRAINT")) {
          return normalize(specs.get(i + 1));
        }
      }
      return fallback;
    }
  }

  // ---------------------------------------------------------------- utilitaires statiques

  /** Premiers mots de l'instruction, pour l'avertissement (ex. « CREATE SEQUENCE », « GRANT »). */
  static String kind(String st) {
    String[] w = st.strip().split("\\s+");
    String first = w[0].toUpperCase(Locale.ROOT);
    if (first.equals("CREATE") || first.equals("ALTER") || first.equals("DROP")) {
      int i = 1;
      StringBuilder sb = new StringBuilder(first);
      while (i < w.length && i < 5) {
        String x = w[i].toUpperCase(Locale.ROOT);
        sb.append(' ').append(x);
        if (!(x.equals("OR") || x.equals("REPLACE") || x.equals("UNIQUE") || x.equals("BITMAP")
            || x.equals("MATERIALIZED") || x.equals("GLOBAL") || x.equals("TEMPORARY")
            || x.equals("FORCE") || x.equals("PUBLIC") || x.equals("EDITIONABLE"))) {
          break;
        }
        i++;
      }
      return sb.toString();
    }
    return first;
  }

  static String abbreviate(String st) {
    String s = st.replaceAll("\\s+", " ");
    return s.length() > 80 ? s.substring(0, 80) + "..." : s;
  }

  /** Normalise un identifiant : non quoté → MAJUSCULES ; quoté → tel quel, sans guillemets. */
  static String normalize(String id) {
    String s = id.strip();
    if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
      return s.substring(1, s.length() - 1).replace("\"\"", "\"");
    }
    return s.toUpperCase(Locale.ROOT);
  }

  static List<String> normalizeAll(List<String> ids) {
    if (ids == null) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (String id : ids) {
      out.add(normalize(id));
    }
    return out;
  }

  static List<String> identList(String csv) {
    if (csv == null || csv.isBlank()) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (String p : csv.split(",")) {
      out.add(normalize(p));
    }
    return out;
  }

  /** Découpe un nom qualifié en parties normalisées (points hors guillemets). */
  static String[] splitAll(String qualified) {
    List<String> parts = new ArrayList<>();
    Matcher m = Pattern.compile(ID).matcher(qualified);
    while (m.find()) {
      parts.add(normalize(m.group()));
    }
    return parts.toArray(new String[0]);
  }

  /** @return {schéma ou null, nom} */
  static String[] splitQualified(String qualified) {
    String[] p = splitAll(qualified);
    return new String[] {p.length > 1 ? p[p.length - 2] : null, p[p.length - 1]};
  }

  /** Retire tout ce qui suit la parenthèse fermante de la liste de colonnes (clauses de stockage). */
  static String stripAfterColumnList(String st) {
    int open = -1;
    int depth = 0;
    int n = st.length();
    for (int i = 0; i < n; i++) {
      char c = st.charAt(i);
      if (c == '"' || c == '\'') {
        int j = i + 1;
        while (j < n && st.charAt(j) != c) {
          j++;
        }
        i = j;
      } else if (c == '(') {
        if (depth == 0 && open < 0) {
          open = i;
        }
        depth++;
      } else if (c == ')') {
        depth--;
        if (depth == 0 && open >= 0) {
          return st.substring(0, i + 1);
        }
      }
    }
    return st;
  }

  /** Positions {ouvrante, fermante} de la liste de colonnes, ou null. */
  static int[] listBounds(String st) {
    int open = -1;
    int depth = 0;
    int n = st.length();
    for (int i = 0; i < n; i++) {
      char c = st.charAt(i);
      if (c == '"' || c == '\'') {
        int j = i + 1;
        while (j < n && st.charAt(j) != c) {
          j++;
        }
        i = j;
      } else if (c == '(') {
        if (depth == 0 && open < 0) {
          open = i;
        }
        depth++;
      } else if (c == ')') {
        depth--;
        if (depth == 0 && open >= 0) {
          return new int[] {open, i};
        }
      }
    }
    return null;
  }

  /** Découpe sur les virgules de premier niveau, hors chaînes et identifiants quotés. */
  static List<String> topLevelItems(String list) {
    List<String> items = new ArrayList<>();
    int depth = 0;
    int start = 0;
    int n = list.length();
    for (int i = 0; i < n; i++) {
      char c = list.charAt(i);
      if (c == '"' || c == '\'') {
        int j = i + 1;
        while (j < n && list.charAt(j) != c) {
          j++;
        }
        i = j;
      } else if (c == '(') {
        depth++;
      } else if (c == ')') {
        depth--;
      } else if (c == ',' && depth == 0) {
        items.add(list.substring(start, i));
        start = i + 1;
      }
    }
    items.add(list.substring(start));
    return items;
  }

  /**
   * Dernier recours : reconstruit un CREATE TABLE minimal. Pour chaque colonne on ne garde que nom,
   * type, NOT NULL, PRIMARY KEY et REFERENCES en ligne (CHECK, DEFAULT, IDENTITY, colonnes
   * virtuelles... sont abandonnés) ; les contraintes CHECK/UNIQUE sont retirées.
   */
  static String rebuildSanitized(String st) {
    int[] b = listBounds(st);
    if (b == null) {
      return null;
    }
    List<String> kept = new ArrayList<>();
    for (String raw : topLevelItems(st.substring(b[0] + 1, b[1]))) {
      String item = raw.strip();
      if (item.isEmpty() || DROPPED_CONSTRAINT.matcher(item).matches()) {
        continue;
      }
      String up = item.toUpperCase(Locale.ROOT);
      if (up.startsWith("CONSTRAINT") || up.startsWith("PRIMARY") || up.startsWith("FOREIGN")) {
        kept.add(item);
        continue;
      }
      Matcher cm = COL_ITEM.matcher(item);
      if (!cm.matches()) {
        continue;
      }
      String rest = cm.group(2).strip();
      String type = "VIRTUAL"; // colonne virtuelle sans type déclaré
      Matcher tm = COL_TYPE.matcher(rest + " ");
      if (!rest.regionMatches(true, 0, "AS ", 0, 3)
          && !rest.regionMatches(true, 0, "GENERATED", 0, 9)
          && tm.matches()) {
        type = tm.group(1).replace("*", String.valueOf(STAR));
        if (type.regionMatches(true, 0, "RAW", 0, 3)) {
          type = "RAW_" + type.substring(3); // RAW est un mot réservé pour JSQLParser
        }
        rest = rest.substring(tm.group(1).length());
      }
      StringBuilder col = new StringBuilder(cm.group(1)).append(' ').append(type);
      if (NOT_NULL.matcher(rest).find()) {
        col.append(" NOT NULL");
      }
      if (PK_INLINE.matcher(rest).find()) {
        col.append(" PRIMARY KEY");
      }
      Matcher rm = REF_INLINE.matcher(rest);
      if (rm.find()) {
        col.append(' ').append(rm.group());
      }
      kept.add(col.toString());
    }
    return st.substring(0, b[0] + 1) + String.join(", ", kept) + ")";
  }

  /** Retire les bruits Oracle propres aux contraintes (USING INDEX ..., ENABLE, ...). */
  static String stripConstraintNoise(String st) {
    String s = USING_INDEX.matcher(st).replaceAll("");
    StringBuilder out = new StringBuilder();
    Matcher m = QUOTED_OR_PLAIN.matcher(s);
    while (m.find()) {
      String part = m.group();
      char c = part.charAt(0);
      out.append(c == '"' || c == '\'' ? part : CONSTRAINT_STATE.matcher(part).replaceAll(""));
    }
    return out.toString();
  }
}
