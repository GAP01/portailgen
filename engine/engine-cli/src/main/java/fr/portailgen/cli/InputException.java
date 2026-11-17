package fr.portailgen.cli;

/** Erreur d'entrée utilisateur (fichier absent, JSON invalide, connexion impossible) : code retour 2. */
final class InputException extends RuntimeException {
  InputException(String message) {
    super(message);
  }
}
