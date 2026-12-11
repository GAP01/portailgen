package fr.portailgen.api;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Source dont le contexte est remplaçable à chaud ; les requêtes déjà commencées gardent l'ancien contexte. */
public final class SwappablePortailContextSource implements PortailContextSource {

  private final AtomicReference<PortailContext> current;

  public SwappablePortailContextSource(PortailContext initial) {
    this.current = new AtomicReference<>(Objects.requireNonNull(initial));
  }

  @Override
  public PortailContext current() {
    return current.get();
  }

  public void replace(PortailContext next) {
    current.set(Objects.requireNonNull(next));
  }
}
