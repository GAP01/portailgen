package fr.portailgen.core.overrides;

import fr.portailgen.core.detect.AnalysisReport;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaBadge;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Applique les corrections manuelles sur le résultat de détection. Les entrées périmées deviennent des avertissements. */
public final class OverridesMerger {

  public AnalysisReport merge(AnalysisReport detected, Overrides overrides) {
    MetaModel in = detected.model();
    List<String> warnings = new ArrayList<>(detected.warnings());

    List<MetaTable> tables = new ArrayList<>();
    for (MetaTable t : in.tables()) {
      Overrides.TableOverride to = overrides.tables().get(t.name());
      tables.add(to == null ? t : applyTable(t, to, warnings));
    }
    for (String name : overrides.tables().keySet()) {
      if (in.table(name).isEmpty()) {
        warnings.add("Correction ignorée : la table « " + name + " » n'existe plus dans le modèle.");
      }
    }
    MetaModel base = new MetaModel(in.source(), tables, in.links(), in.centralTable());

    Map<String, MetaLink> links = new LinkedHashMap<>();
    for (MetaLink l : in.links()) {
      Overrides.LinkOverride lo = overrides.links().get(l.id());
      links.put(l.id(), lo == null || lo.kind() == null ? l
          : new MetaLink(l.id(), l.fromTable(), l.fromColumns(), l.toTable(), l.toColumns(),
              lo.kind(), l.source(), l.confidence()));
    }
    for (String id : overrides.links().keySet()) {
      if (!links.containsKey(id)) {
        warnings.add("Correction ignorée : le lien « " + id + " » n'existe plus dans le modèle.");
      }
    }
    for (String id : overrides.removedLinks()) {
      if (links.remove(id) == null) {
        warnings.add("Suppression ignorée : le lien « " + id + " » n'existe plus dans le modèle.");
      }
    }
    for (Overrides.ExtraLink e : overrides.extraLinks()) {
      buildExtra(base, e, warnings).ifPresent(l -> links.put(l.id(), l));
    }

    String central = in.centralTable();
    if (overrides.centralTable() != null) {
      if (base.table(overrides.centralTable()).isPresent()) {
        central = overrides.centralTable();
      } else {
        warnings.add("Correction ignorée : la table centrale « " + overrides.centralTable()
            + " » n'existe pas dans le modèle.");
      }
    }

    return new AnalysisReport(new MetaModel(in.source(), tables, List.copyOf(links.values()), central),
        List.copyOf(warnings));
  }

  private static MetaTable applyTable(MetaTable t, Overrides.TableOverride o, List<String> warnings) {
    List<MetaColumn> cols = new ArrayList<>();
    for (MetaColumn c : t.columns()) {
      Overrides.ColumnOverride co = o.columns().get(c.name());
      if (co == null) {
        cols.add(c);
        continue;
      }
      cols.add(new MetaColumn(c.name(), co.label() != null ? co.label() : c.label(), c.type(), c.nativeType(),
          c.length(), c.precision(), c.scale(), c.nullable(), co.hidden() != null ? co.hidden() : c.hidden()));
    }
    for (String cn : o.columns().keySet()) {
      if (t.columns().stream().noneMatch(c -> c.name().equals(cn))) {
        warnings.add("Correction ignorée : la colonne « " + t.name() + "." + cn + " » n'existe plus dans le modèle.");
      }
    }
    java.util.Set<String> hidden = new java.util.HashSet<>();
    cols.stream().filter(MetaColumn::hidden).forEach(c -> hidden.add(c.name()));
    // Colonnes détectées : celles masquées par la correction en sortent ; une liste corrigée explicitement est gardée.
    List<String> detectedList = visible(t.listColumns(), hidden);
    List<String> detectedSearch = visible(t.searchColumns(), hidden);
    List<String> display = knownColumns(t, o.displayColumns(), "colonnes d'affichage", warnings, t.displayColumns());
    List<String> list = knownColumns(t, o.listColumns(), "colonnes de liste", warnings,
        o.displayColumns() != null ? displayFirst(display, detectedList) : detectedList);
    List<String> search = knownColumns(t, o.searchColumns(), "colonnes de recherche", warnings, detectedSearch);
    warnHidden(t, o.listColumns(), list, hidden, "colonnes de liste", warnings);
    warnHidden(t, o.searchColumns(), search, hidden, "colonnes de recherche", warnings);
    MetaBadge badge = t.badge();
    if (o.badge() != null) {
      String col = o.badge().column();
      if (col != null && hasColumn(t, col)) {
        badge = o.badge();
      } else {
        warnings.add("Correction ignorée : colonne de pastille inconnue pour « " + t.name() + " » : ["
            + col + "].");
      }
    }
    return new MetaTable(t.name(), o.label() != null ? o.label() : t.label(), cols, t.primaryKey(), display,
        list, search, badge);
  }

  private static List<String> visible(List<String> columns, java.util.Set<String> hidden) {
    return columns.stream().filter(c -> !hidden.contains(c)).toList();
  }

  /** Liste corrigée explicitement qui nomme une colonne masquée : gardée telle quelle, mais signalée. */
  private static void warnHidden(MetaTable t, List<String> wanted, List<String> applied, java.util.Set<String> hidden,
      String what, List<String> warnings) {
    if (wanted == null || applied != wanted) {
      return;
    }
    List<String> named = wanted.stream().filter(hidden::contains).toList();
    if (!named.isEmpty()) {
      warnings.add("Attention : " + what + " de « " + t.name() + " » : colonne(s) masquée(s) " + named
          + " conservée(s) car demandée(s) explicitement.");
    }
  }

  /** Colonnes de liste détectées, réordonnées pour commencer par les colonnes d'affichage corrigées (6 au plus). */
  private static List<String> displayFirst(List<String> display, List<String> detected) {
    if (detected.isEmpty()) {
      return detected;
    }
    List<String> out = new ArrayList<>(display);
    detected.stream().filter(c -> !out.contains(c)).forEach(out::add);
    return List.copyOf(out.size() > 6 ? out.subList(0, 6) : out);
  }

  /** Applique la correction si toutes ses colonnes existent ; sinon garde la valeur détectée et avertit. */
  private static List<String> knownColumns(MetaTable t, List<String> wanted, String what, List<String> warnings,
      List<String> detected) {
    if (wanted == null) {
      return detected;
    }
    List<String> unknown = wanted.stream().filter(d -> !hasColumn(t, d)).toList();
    if (unknown.isEmpty()) {
      return wanted;
    }
    warnings.add("Correction ignorée : " + what + " inconnues pour « " + t.name() + " » : " + unknown + ".");
    return detected;
  }

  private static Optional<MetaLink> buildExtra(MetaModel m, Overrides.ExtraLink e, List<String> warnings) {
    String desc = e.fromTable() + "(" + String.join(",", e.fromColumns()) + ")->" + e.toTable();
    Optional<MetaTable> from = e.fromTable() == null ? Optional.empty() : m.table(e.fromTable());
    Optional<MetaTable> to = e.toTable() == null ? Optional.empty() : m.table(e.toTable());
    if (from.isEmpty() || to.isEmpty() || e.kind() == null || e.fromColumns().isEmpty()) {
      warnings.add("Lien ajouté ignoré : « " + desc + " » référence une table inconnue ou est incomplet.");
      return Optional.empty();
    }
    List<String> toCols = e.toColumns().isEmpty() ? to.get().primaryKey() : e.toColumns();
    if (toCols.isEmpty()) {
      warnings.add("Lien ajouté ignoré : « " + desc + " » cible une table sans clé primaire.");
      return Optional.empty();
    }
    boolean fromOk = e.fromColumns().stream().allMatch(c -> hasColumn(from.get(), c));
    boolean toOk = toCols.stream().allMatch(c -> hasColumn(to.get(), c));
    if (!fromOk || !toOk || e.fromColumns().size() != toCols.size()) {
      warnings.add("Lien ajouté ignoré : « " + desc
          + " » référence une colonne inconnue ou un nombre de colonnes incohérent.");
      return Optional.empty();
    }
    return Optional.of(new MetaLink(MetaLink.idOf(e.fromTable(), e.fromColumns(), e.toTable()),
        e.fromTable(), e.fromColumns(), e.toTable(), toCols, e.kind(), LinkSource.MANUAL, 1.0));
  }

  private static boolean hasColumn(MetaTable t, String c) {
    return t.columns().stream().anyMatch(x -> x.name().equals(c));
  }
}
