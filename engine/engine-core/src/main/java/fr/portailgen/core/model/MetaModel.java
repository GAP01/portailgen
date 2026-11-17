package fr.portailgen.core.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;
import java.util.Optional;

public record MetaModel(String source, List<MetaTable> tables, List<MetaLink> links, String centralTable) {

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
}
