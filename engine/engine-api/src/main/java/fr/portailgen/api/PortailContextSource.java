package fr.portailgen.api;

/**
 * Fournit le contexte courant du portail. Chaque requête lit {@link #current()} une seule fois et n'utilise que ce
 * contexte : une requête en cours se termine sur l'ancien métamodèle même s'il est remplacé entre-temps.
 */
public interface PortailContextSource {

  PortailContext current();

  /** Source à contexte fixe (cas d'un backend client : métamodèle lu au démarrage). */
  static PortailContextSource fixed(PortailContext c) {
    return () -> c;
  }
}
