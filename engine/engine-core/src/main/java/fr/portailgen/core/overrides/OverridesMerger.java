package fr.portailgen.core.overrides;

import fr.portailgen.core.detect.AnalysisReport;
import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaBadge;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaSeedHints;
import fr.portailgen.core.model.MetaShortcut;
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

    List<MetaLink> finalLinks = List.copyOf(links.values());
    MetaModel withLinks = new MetaModel(in.source(), tables, finalLinks, central);
    List<MetaShortcut> shortcuts = new ArrayList<>(in.shortcuts());
    for (Overrides.ShortcutOverride s : overrides.shortcuts()) {
      buildShortcut(withLinks, s, warnings).ifPresent(shortcuts::add);
    }
    MetaSeedHints hints = buildSeedHints(withLinks, in.seedHints(), overrides, warnings);

    List<String> entryPoints = buildEntryPoints(withLinks, overrides.entryPoints(), warnings);

    return new AnalysisReport(
        new MetaModel(in.source(), tables, finalLinks, central, List.copyOf(shortcuts), hints, entryPoints),
        List.copyOf(warnings));
  }

  private static List<String> buildEntryPoints(MetaModel m, List<String> wanted, List<String> warnings) {
    if (wanted == null) {
      return List.of();
    }
    if (wanted.isEmpty()) {
      warnings.add("Correction ignorée : la liste entryPoints est vide ; toutes les tables restent des points d'entrée.");
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (String name : wanted) {
      if (m.table(name).isEmpty()) {
        warnings.add("Point d'entrée ignoré : la table « " + name + " » n'existe pas dans le modèle.");
      } else if (!out.contains(name)) {
        out.add(name);
      }
    }
    return List.copyOf(out);
  }

  private static Optional<MetaShortcut> buildShortcut(MetaModel m, Overrides.ShortcutOverride s,
      List<String> warnings) {
    String desc = MetaShortcut.idOf(s.table(), s.via(), s.fromColumn(), s.toColumn());
    String prefix = "Raccourci ignoré : « " + desc + " » ";
    if (s.table() == null || m.table(s.table()).isEmpty()) {
      warnings.add(prefix + "référence une table inconnue.");
      return Optional.empty();
    }
    if (s.via() == null || m.table(s.via()).isEmpty()) {
      warnings.add(prefix + "référence une table intermédiaire (via) inconnue.");
      return Optional.empty();
    }
    Optional<MetaLink> from = singleColumnLink(m, s.via(), s.fromColumn())
        .filter(l -> l.toTable().equals(s.table()));
    if (from.isEmpty()) {
      warnings.add(prefix + "dont « " + s.fromColumn() + " » n'est pas un lien de « " + s.via()
          + " » vers « " + s.table() + " ».");
      return Optional.empty();
    }
    Optional<MetaLink> to = singleColumnLink(m, s.via(), s.toColumn());
    if (to.isEmpty()) {
      warnings.add(prefix + "dont « " + s.toColumn() + " » n'est pas un lien de « " + s.via() + " ».");
      return Optional.empty();
    }
    MetaTable target = m.table(to.get().toTable()).orElseThrow();
    if (target.primaryKey().isEmpty()) {
      warnings.add(prefix + "cible une table sans clé primaire (« " + target.name() + " »).");
      return Optional.empty();
    }
    MetaTable via = m.table(s.via()).orElseThrow();
    List<String> viaColumns = new ArrayList<>();
    for (String c : s.viaColumns()) {
      if (hasColumn(via, c)) {
        viaColumns.add(c);
      } else {
        warnings.add("Raccourci « " + desc + " » : colonne « " + c + " » inconnue dans « " + s.via()
            + " », retirée.");
      }
    }
    return Optional.of(new MetaShortcut(desc, s.table(), s.via(), s.fromColumn(), s.toColumn(), target.name(),
        s.label() != null ? s.label() : target.label(), List.copyOf(viaColumns)));
  }

  private static Optional<MetaLink> singleColumnLink(MetaModel m, String table, String column) {
    if (column == null) {
      return Optional.empty();
    }
    return m.linksFrom(table).stream().filter(l -> l.fromColumns().equals(List.of(column))).findFirst();
  }

  private static MetaSeedHints buildSeedHints(MetaModel m, MetaSeedHints existing, Overrides overrides,
      List<String> warnings) {
    Map<String, MetaSeedHints.TableSeed> out = new LinkedHashMap<>(existing.tables());
    for (Map.Entry<String, Overrides.TableOverride> e : overrides.tables().entrySet()) {
      Optional<MetaTable> t = m.table(e.getKey());
      if (t.isEmpty()) {
        continue; // déjà signalée
      }
      Overrides.TableOverride to = e.getValue();
      Map<String, MetaSeedHints.ColumnFake> fakes = new LinkedHashMap<>();
      for (Map.Entry<String, Overrides.ColumnOverride> ce : to.columns().entrySet()) {
        Overrides.ColumnOverride co = ce.getValue();
        Optional<MetaColumn> col = t.get().columns().stream().filter(c -> c.name().equals(ce.getKey())).findFirst();
        if (col.isEmpty()) {
          continue;
        }
        if (co.fake() == null && (co.fakeValues() == null || co.fakeValues().isEmpty())) {
          if (co.codes() != null && !co.codes().isEmpty()
              && MetaSeedHints.compatibleTypes("code").contains(col.get().type())) {
            fakes.put(ce.getKey(), new MetaSeedHints.ColumnFake("code", List.copyOf(co.codes().keySet())));
          }
          continue;
        }
        String where = t.get().name() + "." + ce.getKey();
        String fake = co.fake() != null ? co.fake() : "code";
        if (!MetaSeedHints.FAKES.contains(fake)) {
          warnings.add("Indication ignorée : fake « " + fake + " » inconnu pour « " + where
              + " » ; valeurs admises : " + MetaSeedHints.FAKES + ".");
        } else if (!MetaSeedHints.compatibleTypes(fake).contains(col.get().type())) {
          warnings.add("Indication ignorée : fake « " + fake + " » incompatible avec le type "
              + col.get().type() + " de « " + where + " » (types admis : "
              + MetaSeedHints.compatibleTypes(fake) + ").");
        } else if ("dateFin".equals(fake) && co.fakeValues() != null && !co.fakeValues().isEmpty()
            && t.get().columns().stream().noneMatch(c -> c.name().equals(co.fakeValues().get(0))
                && MetaSeedHints.compatibleTypes("dateFin").contains(c.type()))) {
          warnings.add("Indication ignorée : fake « dateFin » de « " + where + " » : la colonne de début « "
              + co.fakeValues().get(0) + " » n'est pas une colonne de date de la table.");
        } else {
          fakes.put(ce.getKey(), new MetaSeedHints.ColumnFake(fake, co.fakeValues()));
        }
      }
      String mainParent = null;
      Integer min = null;
      Overrides.SeedOverride so = to.seed();
      if (so != null) {
        if (so.mainParent() != null) {
          if (singleColumnLink(m, t.get().name(), so.mainParent()).isPresent()) {
            mainParent = so.mainParent();
          } else {
            warnings.add("Indication ignorée : seed.mainParent « " + so.mainParent() + " » de « "
                + t.get().name() + " » n'est pas la colonne de départ d'un lien.");
          }
        }
        if (so.minPerParent() != null) {
          if (so.minPerParent() < 0) {
            warnings.add("Indication ignorée : seed.minPerParent de « " + t.get().name()
                + " » doit être positif ou nul.");
          } else {
            min = so.minPerParent();
          }
        }
      }
      if (mainParent != null || min != null || !fakes.isEmpty()) {
        out.put(t.get().name(), new MetaSeedHints.TableSeed(mainParent, min, fakes));
      }
    }
    return new MetaSeedHints(out);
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
          c.length(), c.precision(), c.scale(), c.nullable(), co.hidden() != null ? co.hidden() : c.hidden(),
          co.codes() != null ? new LinkedHashMap<>(co.codes()) : c.codes()));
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
