package fr.portailgen.api;

/** Table ou lien absent du metamodele (l'API repond 404). */
public class UnknownObjectException extends RuntimeException {
  public UnknownObjectException(String message) {
    super(message);
  }
}
