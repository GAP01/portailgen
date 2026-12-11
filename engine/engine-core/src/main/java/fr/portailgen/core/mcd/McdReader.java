package fr.portailgen.core.mcd;

import fr.portailgen.core.raw.RawColumn;
import fr.portailgen.core.raw.RawForeignKey;
import fr.portailgen.core.raw.RawSchema;
import fr.portailgen.core.raw.RawTable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lit un MCD NatStar (JSON : une entrée par classe, un objet par attribut) en un {@link RawSchema},
 * comme le fait {@code OracleDdlReader} pour un DDL. Les types sont déduits du nom des colonnes
 * ({@link McdTypeRule}). Tout ce qui n'est pas géré est ignoré avec un avertissement.
 */
public final class McdReader {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private McdReader() {}

  /** Une classe : son contenu JSON et sa clé primaire résolue. */
  private static final class ClassInfo {
    final String name;
    final JsonNode node;
    List<RawColumn> pk = List.of();
    String inheritFrom;

    ClassInfo(String name, JsonNode node) {
      this.name = name;
      this.node = node;
    }
  }

  public static RawSchema read(Path file) {
    String fileName = file.getFileName() == null ? file.toString() : file.getFileName().toString();
    JsonNode root;
    try {
      root = MAPPER.readTree(Files.readAllBytes(file));
    } catch (IOException e) {
      throw new UncheckedIOException("Lecture impossible du MCD " + fileName, e);
    } catch (JacksonException e) {
      throw new IllegalArgumentException(
          "MCD invalide (" + fileName + ") : JSON illisible. " + e.getOriginalMessage(), e);
    }
    if (root == null || !root.isObject()) {
      throw new IllegalArgumentException(
          "MCD invalide (" + fileName + ") : la racine doit être un objet JSON (une entrée par classe).");
    }
    return new Run(root).run();
  }

  private static final class Run {
    private final JsonNode root;
    private final List<String> warnings = new ArrayList<>();
    private final Map<String, ClassInfo> classes = new LinkedHashMap<>();
    private final List<String> unknownTypes = new ArrayList<>();
    private final Map<String, List<String>> absentTargets = new LinkedHashMap<>();

    Run(JsonNode root) {
      this.root = root;
    }

    RawSchema run() {
      for (var e : root.properties()) {
        if (e.getValue().isObject()) {
          classes.put(e.getKey(), new ClassInfo(e.getKey(), e.getValue()));
        } else {
          warnings.add("Classe " + e.getKey() + " ignorée : ce n'est pas un objet.");
        }
      }
      for (ClassInfo c : classes.values()) {
        declarePrimaryKey(c);
      }
      for (ClassInfo c : classes.values()) {
        resolveInheritance(c, new HashSet<>());
      }
      List<RawTable> tables = new ArrayList<>();
      List<RawForeignKey> fks = new ArrayList<>();
      for (ClassInfo c : classes.values()) {
        tables.add(buildTable(c, fks));
      }
      if (!unknownTypes.isEmpty()) {
        warnings.add("Colonnes de type inconnu, traitées comme texte : " + String.join(", ", unknownTypes));
      }
      absentTargets.forEach((target, cols) -> warnings.add("Classe cible absente du MCD : " + target
          + " (colonnes sans lien, typées en entier : " + String.join(", ", cols) + ")"));
      return new RawSchema(tables, fks, warnings);
    }

    /** Passe 1 : lit l'entrée PRIMARY, ou déduit la clé de l'unique attribut {@code *_IIDE}. */
    private void declarePrimaryKey(ClassInfo c) {
      for (var a : c.node.properties()) {
        JsonNode v = a.getValue();
        if (v.isObject() && "PRIMARY".equals(text(v, "kind"))) {
          String inherit = text(v, "inherit");
          String variable = text(v, "variable");
          if (inherit != null) {
            c.inheritFrom = inherit;
            if (variable != null) {
              warnings.add(c.name + " : la variable de clé " + variable + " est ignorée (classe héritée de "
                  + inherit + ", clé reprise du parent).");
            }
          } else if (variable != null) {
            c.pk = List.of(simpleColumn(c.name, variable, comment(c.node.get(variable)), false));
          } else {
            warnings.add(c.name + " : entrée PRIMARY sans variable, table listée mais non ouvrable.");
          }
          return;
        }
      }
      List<String> iides = new ArrayList<>();
      for (var a : c.node.properties()) {
        if (a.getValue().isObject() && isPlainColumn(a.getValue()) && a.getKey().endsWith("_IIDE")) {
          iides.add(a.getKey());
        }
      }
      if (iides.size() == 1) {
        String col = iides.get(0);
        warnings.add(c.name + " : pas de clé primaire dans le MCD, " + col + " utilisé comme clé.");
        c.pk = List.of(simpleColumn(c.name, col, comment(c.node.get(col)), false));
      } else {
        warnings.add(c.name + " : pas de clé primaire dans le MCD, table listée mais non ouvrable.");
      }
    }

    /** Résout l'héritage : la clé de la classe fille est celle du parent. */
    private void resolveInheritance(ClassInfo c, Set<String> visiting) {
      String parentName = c.inheritFrom;
      if (parentName == null) {
        return;
      }
      ClassInfo parent = classes.get(parentName);
      String problem = null;
      if (parent == null) {
        problem = "classe parente " + parentName + " absente du MCD";
      } else if (!visiting.add(c.name)) {
        problem = "héritage circulaire";
      } else {
        resolveInheritance(parent, visiting);
        if (parent.pk.isEmpty()) {
          problem = "le parent " + parentName + " n'a pas de clé";
        }
      }
      if (problem != null) {
        c.inheritFrom = null;
        warnings.add(c.name + " : " + problem + ", héritage ignoré, table listée mais non ouvrable.");
        return;
      }
      c.pk = parent.pk;
    }

    private RawTable buildTable(ClassInfo c, List<RawForeignKey> fks) {
      List<RawColumn> cols = new ArrayList<>();
      Set<String> names = new HashSet<>();
      List<String> pkNames = new ArrayList<>();
      for (RawColumn k : c.pk) {
        cols.add(new RawColumn(k.name(), k.nativeType(), k.length(), k.precision(), k.scale(), false, k.comment()));
        names.add(k.name());
        pkNames.add(k.name());
      }
      if (c.inheritFrom != null) {
        fks.add(new RawForeignKey("FK_" + c.name + "_" + pkNames.get(0), c.name, pkNames, c.inheritFrom,
            pkNames, false));
      }
      for (var a : c.node.properties()) {
        String attr = a.getKey();
        JsonNode v = a.getValue();
        if ("descr".equals(attr) && v.isString()) {
          continue;
        }
        if (!v.isObject()) {
          warnings.add(c.name + "." + attr + " ignoré : l'attribut n'est pas un objet.");
          continue;
        }
        String kind = text(v, "kind");
        if ("PRIMARY".equals(kind) || "SETOF".equals(kind) || "YES".equalsIgnoreCase(text(v, "memory"))) {
          continue;
        }
        if (kind != null && !"REFTO".equals(kind)) {
          warnings.add(c.name + "." + attr + " ignoré : kind inconnu (" + kind + ").");
          continue;
        }
        if (!names.add(attr)) {
          continue; // déjà présent comme colonne de clé
        }
        cols.add("REFTO".equals(kind) ? refColumn(c, attr, v, fks) : simpleColumn(c.name, attr, comment(v), true));
      }
      return new RawTable(null, c.name, cols, pkNames, text(c.node, "descr"));
    }

    private RawColumn refColumn(ClassInfo c, String attr, JsonNode v, List<RawForeignKey> fks) {
      String target = text(v, "refclass");
      ClassInfo t = target == null ? null : classes.get(target);
      String comment = comment(v);
      if (t == null) {
        if (target != null) {
          absentTargets.computeIfAbsent(target, k -> new ArrayList<>()).add(c.name + "." + attr);
        } else {
          warnings.add(c.name + "." + attr + " : REFTO sans refclass, traité comme colonne simple.");
        }
        return new RawColumn(attr, "NUMBER", null, 18, 0, true, comment);
      }
      if (t.pk.isEmpty()) {
        warnings.add(c.name + "." + attr + " : la classe cible " + target + " n'a pas de clé, pas de lien.");
        return new RawColumn(attr, "NUMBER", null, 18, 0, true, comment);
      }
      RawColumn key = t.pk.get(0);
      fks.add(new RawForeignKey("FK_" + c.name + "_" + attr, c.name, List.of(attr), target,
          t.pk.stream().map(RawColumn::name).toList(), false));
      // les auto-références restent nullables pour permettre la génération de données
      return new RawColumn(attr, key.nativeType(), key.length(), key.precision(), key.scale(), t == c, comment);
    }

    private RawColumn simpleColumn(String table, String name, String comment, boolean nullable) {
      String letter = McdTypeRule.typeLetter(name);
      if (letter == null) {
        unknownTypes.add(table + "." + name);
        return new RawColumn(name, "VARCHAR2", null, null, null, nullable, comment);
      }
      return switch (letter) {
        case "D" -> new RawColumn(name, "DATE", null, null, null, nullable, comment);
        case "I", "E" -> new RawColumn(name, "NUMBER", null, 18, 0, nullable, comment);
        case "F" -> new RawColumn(name, "NUMBER", null, 18, 2, nullable, comment);
        default -> new RawColumn(name, "VARCHAR2", null, null, null, nullable, comment);
      };
    }

    private static boolean isPlainColumn(JsonNode v) {
      return text(v, "kind") == null && !"YES".equalsIgnoreCase(text(v, "memory"));
    }

    /** Libellé court ({@code text}) sinon description longue ({@code descr}). */
    private static String comment(JsonNode v) {
      if (v == null) {
        return null;
      }
      String text = text(v, "text");
      if (text != null && !text.isBlank()) {
        return text;
      }
      String descr = text(v, "descr");
      return descr == null || descr.isBlank() ? null : descr;
    }

    private static String text(JsonNode node, String field) {
      JsonNode v = node.get(field);
      return v == null || !v.isString() ? null : v.stringValue();
    }
  }
}
