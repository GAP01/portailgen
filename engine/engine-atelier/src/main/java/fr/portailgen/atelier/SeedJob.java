package fr.portailgen.atelier;

import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.seed.DemoSchemaWriter;
import fr.portailgen.core.seed.FakeDataGenerator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.postgresql.ds.PGSimpleDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

/**
 * Génération des données de démonstration en tâche de fond : une seule à la fois, sur un fil propre à l'atelier, avec
 * sa propre connexion en écriture (jamais celle, en lecture seule, du portail).
 */
public final class SeedJob implements AutoCloseable {

  private static final Logger LOG = LoggerFactory.getLogger(SeedJob.class);

  public enum State { IDLE, RUNNING, DONE, FAILED, REFUSED }

  /** {@code message} : bilan, ou raison de l'échec / du refus (null au repos et en cours). */
  public record Status(State state, String message, List<String> warnings) {
  }

  private static final Status IDLE = new Status(State.IDLE, null, List.of());

  private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "atelier-seed");
    t.setDaemon(true);
    return t;
  });
  private volatile Status status = IDLE;

  Status status() {
    return status;
  }

  /** Lance la génération ; 409 si une autre est en cours. {@code onDone} est appelé après un succès. */
  synchronized Status start(AtelierProject project, MetaModel model, int rows, long seed, boolean force,
      Runnable onDone) {
    if (status.state() == State.RUNNING) {
      throw new AtelierService.Refus(HttpStatus.CONFLICT, "Une génération de données est déjà en cours.");
    }
    status = new Status(State.RUNNING, null, List.of());
    executor.execute(() -> run(project, model, rows, seed, force, onDone));
    return status;
  }

  private void run(AtelierProject project, MetaModel model, int rows, long seed, boolean force, Runnable onDone) {
    try {
      PGSimpleDataSource ds = new PGSimpleDataSource();
      ds.setUrl(project.jdbcUrl());
      ds.setUser(project.user());
      ds.setPassword(project.password());
      ds.setLoginTimeout(10);
      List<String> warnings = new DemoSchemaWriter().recreate(ds, model, force);
      new FakeDataGenerator().fill(ds, model, rows, seed);
      try {
        onDone.run();
      } catch (RuntimeException e) {
        LOG.warn("Contexte non rafraîchi après la génération : {}", e.toString());
        warnings = new java.util.ArrayList<>(warnings);
        warnings.add("Comptes non rafraîchis : " + e.getMessage());
      }
      status = new Status(State.DONE, "Base de démonstration remplie : " + rows + " lignes dans "
          + model.centralTable() + " (graine " + seed + ")", warnings);
    } catch (DemoSchemaWriter.NotADemoDatabaseException e) {
      status = new Status(State.REFUSED, e.getMessage(), List.of());
    } catch (RuntimeException e) {
      LOG.warn("Génération des données en échec : {}", e.toString());
      status = new Status(State.FAILED, "Génération impossible : " + e.getMessage(), List.of());
    }
  }

  @Override
  public void close() {
    executor.shutdownNow();
  }
}
