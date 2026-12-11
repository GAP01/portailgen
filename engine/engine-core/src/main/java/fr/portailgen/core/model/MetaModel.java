package fr.portailgen.core.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;
import java.util.Optional;

public record MetaModel(String source, List<MetaTable> tables, List<MetaLink> links, String centralTable,
    List<MetaShortcut> shortcuts, MetaSeedHints seedHints,
    List<String> entryPoints) {

  public MetaModel {
    shortcuts = shortcuts == null ? List.of() : shortcuts;
    seedHints = seedHints == null ? MetaSeedHints.empty() : seedHints;
    entryPoints = entryPoints == null ? List.of() : entryPoints;
  }

  public MetaModel(String source, List<MetaTable> tables, List<MetaLink> links, String centralTable,
      List<MetaShortcut> shortcuts, MetaSeedHints seedHints) {
    this(source, tables, links, centralTable, shortcuts, seedHints, List.of());
  }

  public MetaModel(String source, List<MetaTable> tables, List<MetaLink> links, String centralTable) {
    this(source, tables, links, centralTable, List.of(), MetaSeedHints.empty(), List.of());
  }

  /** Vrai si la table est un point d'entrée ; une liste vide signifie que toutes les tables le sont. */
  @JsonIgnore
  public boolean isEntryPoint(String table) {
    return entryPoints.isEmpty() || entryPoints.contains(table);
  }

  /** Recherche par nom exact (sensible à la casse). */
  @JsonIgnore
  public Optional<MetaTable> table(String name) {
    return tables.stream().filter(t -> t.name().equals(name)).findFirst();
  }

  @JsonIgnore
  public List<MetaLink> linksFrom(String table) {
    return links.stream().filter(l -> l.fromTable().equals(table)).toList();
  }

  @JsonIgnore
  public List<MetaLink> linksTo(String table) {
    return links.stream().filter(l -> l.toTable().equals(table)).toList();
  }

  @JsonIgnore
  public List<MetaShortcut> shortcutsFrom(String table) {
    return shortcuts.stream().filter(s -> s.table().equals(table)).toList();
  }
}
