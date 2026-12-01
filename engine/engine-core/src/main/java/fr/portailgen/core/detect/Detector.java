package fr.portailgen.core.detect;

import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.model.SqlType;
import fr.portailgen.core.raw.RawColumn;
import fr.portailgen.core.raw.RawForeignKey;
import fr.portailgen.core.raw.RawSchema;
import fr.portailgen.core.raw.RawTable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.TreeMap;

/** Transforme un {@link RawSchema} en {@link MetaModel}. */
public final class Detector {

  public AnalysisReport detect(RawSchema raw, String source) {
    List<String> warnings = new ArrayList<>(raw.warnings());
    Map<String, RawTable> byName = new HashMap<>();
    Map<String, RawTable> byUpper = new HashMap<>();
    for (RawTable t : raw.tables()) {
      byName.put(t.name(), t);
      byUpper.putIfAbsent(t.name().toUpperCase(Locale.ROOT), t);
      if (t.primaryKey().isEmpty()) {
        warnings.add("Table " + t.name() + " sans clé primaire : lignes non ouvrables");
      }
    }

    List<MetaLink> links = new ArrayList<>();
    Set<String> declaredCover = new HashSet<>();
    Set<String> ids = new HashSet<>();

    for (RawForeignKey fk : raw.foreignKeys()) {
      RawTable from = byName.get(fk.fromTable());
      RawTable to = byName.get(fk.toTable());
      if (from == null || to == null) {
        warnings.add("Clé étrangère " + fk.constraintName() + " : table inconnue ("
            + (from == null ? fk.fromTable() : fk.toTable()) + "), lien ignoré");
        continue;
      }
      List<String> toCols = fk.toColumns().isEmpty() ? to.primaryKey() : fk.toColumns();
      if (toCols.isEmpty()) {
        warnings.add("Clé étrangère " + fk.constraintName() + " : la table " + to.name()
            + " n'a pas de clé primaire, lien ignoré");
        continue;
      }
      LinkKind kind = fk.onDeleteCascade() || insidePk(from, fk.fromColumns())
          ? LinkKind.COMPOSITION : LinkKind.REFERENCE;
      String id = MetaLink.idOf(from.name(), fk.fromColumns(), to.name());
      if (!ids.add(id)) {
        continue;
      }
      links.add(new MetaLink(id, from.name(), List.copyOf(fk.fromColumns()), to.name(),
          List.copyOf(toCols), kind, LinkSource.DECLARED_FK, 1.0));
      declaredCover.add(from.name() + "|" + String.join(",", fk.fromColumns()));
    }

    for (RawTable t : raw.tables()) {
      for (RawColumn c : t.columns()) {
        if (declaredCover.contains(t.name() + "|" + c.name())) {
          continue;
        }
        RawTable target = null;
        for (String suffix : NamingConventionRule.candidateSuffixes(c.name())) {
          target = byUpper.get(suffix);
          if (target != null) {
            break;
          }
        }
        if (target == null) {
          continue;
        }
        if (target.primaryKey().size() != 1) {
          warnings.add("Colonne " + t.name() + "." + c.name() + " : la table cible " + target.name()
              + " n'a pas de clé primaire à une seule colonne, lien par convention ignoré");
          continue;
        }
        List<String> fromCols = List.of(c.name());
        String id = MetaLink.idOf(t.name(), fromCols, target.name());
        if (!ids.add(id)) {
          continue;
        }
        LinkKind kind = insidePk(t, fromCols) ? LinkKind.COMPOSITION : LinkKind.REFERENCE;
        links.add(new MetaLink(id, t.name(), fromCols, target.name(), List.copyOf(target.primaryKey()),
            kind, LinkSource.NAMING_CONVENTION, 0.8));
      }
    }

    Map<String, Set<String>> linkColumns = new HashMap<>();
    for (MetaLink l : links) {
      linkColumns.computeIfAbsent(l.fromTable(), k -> new HashSet<>()).addAll(l.fromColumns());
    }

    List<MetaTable> tables = new ArrayList<>();
    for (RawTable t : raw.tables()) {
      tables.add(toMeta(t, linkColumns.getOrDefault(t.name(), Set.of())));
    }

    MetaModel model = new MetaModel(source, tables, links, central(raw.tables(), links));
    return new AnalysisReport(model, warnings);
  }

  private static boolean insidePk(RawTable t, List<String> cols) {
    if (cols.isEmpty()) {
      return false;
    }
    for (String name : cols) {
      RawColumn c = t.columns().stream().filter(x -> x.name().equals(name)).findFirst().orElse(null);
      if (c == null || c.nullable() || !t.primaryKey().contains(name)) {
        return false;
      }
    }
    return true;
  }

  private static String central(List<RawTable> tables, List<MetaLink> links) {
    Map<String, Set<String>> incoming = new TreeMap<>();
    for (RawTable t : tables) {
      incoming.put(t.name(), new HashSet<>());
    }
    for (MetaLink l : links) {
      if (!l.fromTable().equals(l.toTable())) {
        incoming.get(l.toTable()).add(l.id());
      }
    }
    String best = null;
    int bestCount = -1;
    for (Map.Entry<String, Set<String>> e : incoming.entrySet()) { // ordre alphabétique
      if (e.getValue().size() > bestCount) {
        best = e.getKey();
        bestCount = e.getValue().size();
      }
    }
    return best;
  }

  private static MetaTable toMeta(RawTable t, Set<String> linkCols) {
    List<MetaColumn> cols = new ArrayList<>();
    for (RawColumn c : t.columns()) {
      cols.add(new MetaColumn(c.name(), label(c.comment(), c.name()), mapType(c), c.nativeType(),
          c.length(), c.precision(), c.scale(), c.nullable(), false));
    }
    List<String> display = new ArrayList<>();
    for (MetaColumn c : cols) {
      if (display.size() < 2 && c.type() == SqlType.STRING && !t.primaryKey().contains(c.name())
          && !linkCols.contains(c.name())) {
        display.add(c.name());
      }
    }
    if (display.isEmpty()) {
      display.addAll(t.primaryKey());
    }
    MetaTable base = new MetaTable(t.name(), label(tableComment(t.comment()), t.name()), cols, List.copyOf(t.primaryKey()),
        List.copyOf(display));
    return new MetaTable(base.name(), base.label(), base.columns(), base.primaryKey(), base.displayColumns(),
        defaultListColumns(base, linkCols), defaultSearchColumns(base), null);
  }

  /** Colonnes d'affichage, puis colonnes visibles hors liens et hors clé numérique technique ; 5 visées, 6 au plus. */
  static List<String> defaultListColumns(MetaTable t, Set<String> linkCols) {
    boolean keyIsDisplay = t.displayColumns().equals(t.primaryKey());
    List<String> out = new ArrayList<>(t.displayColumns());
    for (MetaColumn c : t.columns()) {
      if (out.size() >= 5) {
        break;
      }
      boolean technicalKey = c.type() == SqlType.INTEGER && t.primaryKey().contains(c.name()) && !keyIsDisplay;
      if (!out.contains(c.name()) && !c.hidden() && !linkCols.contains(c.name()) && !technicalKey) {
        out.add(c.name());
      }
    }
    return List.copyOf(out.size() > 6 ? out.subList(0, 6) : out);
  }

  /** Clé primaire, colonnes d'affichage texte, puis colonnes texte au nom évocateur (NOM, PRENOM, NUM, REF, LIB). */
  static List<String> defaultSearchColumns(MetaTable t) {
    Set<String> out = new LinkedHashSet<>(t.primaryKey());
    for (String d : t.displayColumns()) {
      if (isText(t, d)) {
        out.add(d);
      }
    }
    for (MetaColumn c : t.columns()) {
      if (isText(t, c.name()) && Arrays.stream(c.name().toUpperCase(Locale.ROOT).split("_"))
          .anyMatch(SEARCH_SEGMENTS::contains)) {
        out.add(c.name());
      }
    }
    return List.copyOf(out);
  }

  private static final Set<String> SEARCH_SEGMENTS = Set.of("NOM", "PRENOM", "NUM", "REF", "LIB");

  private static boolean isText(MetaTable t, String column) {
    return t.columns().stream().anyMatch(c -> c.name().equals(column)
        && (c.type() == SqlType.STRING || c.type() == SqlType.TEXT));
  }

  private static final Pattern TABLE_MENTION =
      Pattern.compile("\\s*\\((?:[^()]*historis[^()]*|Attention[^()]*)\\)\\s*$", Pattern.CASE_INSENSITIVE);

  /** Commentaire de table sans mention finale « (Classe historisée) » / « (Attention …) » ; vide si rien ne reste. */
  static String tableComment(String comment) {
    if (comment == null) {
      return null;
    }
    String cleaned = TABLE_MENTION.matcher(comment.trim()).replaceFirst("").trim();
    return cleaned.isEmpty() ? comment : cleaned;
  }

  private static String label(String comment, String name) {
    if (comment != null && !comment.isBlank()) {
      return comment.trim();
    }
    return Humanizer.humanize(name);
  }

  static SqlType mapType(RawColumn c) {
    String n = c.nativeType() == null ? "" : c.nativeType().toUpperCase(Locale.ROOT).trim();
    int paren = n.indexOf('(');
    String base = (paren >= 0 ? n.substring(0, paren) : n).trim();
    switch (base) {
      case "VARCHAR2", "NVARCHAR2", "CHAR", "NCHAR", "VARCHAR":
        return SqlType.STRING;
      case "CLOB", "NCLOB", "TEXT":
        return SqlType.TEXT;
      case "INTEGER", "BIGINT", "INT", "SMALLINT":
        return SqlType.INTEGER;
      case "NUMBER":
        boolean scaleZero = c.scale() != null ? c.scale() == 0 : c.precision() != null;
        return scaleZero ? SqlType.INTEGER : SqlType.DECIMAL;
      case "NUMERIC", "DECIMAL", "FLOAT":
        return SqlType.DECIMAL;
      case "DATE":
        return SqlType.DATE;
      case "BOOLEAN":
        return SqlType.BOOLEAN;
      default:
        if (base.startsWith("FLOAT") || base.startsWith("DOUBLE") || base.equals("REAL")
            || base.equals("BINARY_FLOAT") || base.equals("BINARY_DOUBLE")) {
          return SqlType.DECIMAL;
        }
        return base.startsWith("TIMESTAMP") ? SqlType.TIMESTAMP : SqlType.OTHER;
    }
  }
}
