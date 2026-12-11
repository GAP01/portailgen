package fr.portailgen.api.dto;

/** Cible navigable ; label : libellé d'affichage de la ligne cible (fiche seulement, null si inconnu). */
public record LinkRef(String table, String id, String label) {

  public LinkRef(String table, String id) {
    this(table, id, null);
  }
}
