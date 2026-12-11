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

  /** Travail à exécuter en tâche de fond ; renvoie le bilan. */
  interface Task {
    Status run();
  }

  /** Lance la génération ; 409 si une autre est en cours. {@code onDone} est appelé après un succès. */
  synchronized Status start(AtelierProject project, MetaModel model, int rows, long seed, boolean force,
      Runnable onDone) {
    return launch(() -> run(project, model, rows, seed, force, onDone));
  }

  synchronized Status launch(Task task) {
    if (status.state() == State.RUNNING) {
      throw new AtelierService.Refus(HttpStatus.CONFLICT, "Une génération de données est déjà en cours.");
    }
    Status running = new Status(State.RUNNING, null, List.of());
    status = running;
    try {
      executor.execute(() -> {
        Status end;
        try {
          end = task.run();
        } catch (Throwable e) {
          LOG.warn("Génération des données en échec : {}", e.toString());
          end = failed(e);
        }
        status = end;
      });
    } catch (RuntimeException e) {
      status = failed(e);
      throw new AtelierService.Refus(HttpStatus.SERVICE_UNAVAILABLE, "Génération impossible : atelier en arrêt.");
    }
    return running;
  }

  private static Status failed(Throwable e) {
    String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    return new Status(State.FAILED, "Génération impossible : " + m, List.of());
  }

  private Status run(AtelierProject project, MetaModel model, int rows, long seed, boolean force, Runnable onDone) {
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
      return new Status(State.DONE, "Base de démonstration remplie : " + rows + " lignes dans "
          + model.centralTable() + " (graine " + seed + ")", warnings);
    } catch (DemoSchemaWriter.NotADemoDatabaseException e) {
      // Le message du moteur cite l'option --force de la ligne de commande : l'atelier propose son propre bouton.
      String tables = e.tables().isEmpty() ? "" : " (" + String.join(", ", e.tables()) + ")";
      return new Status(State.REFUSED, "La base contient déjà des tables du modèle" + tables
          + " et n'a pas été créée par une génération précédente : utilisez « Écraser quand même » pour la remplacer.",
          List.of());
    }
  }

  @Override
  public void close() {
    executor.shutdownNow();
  }
}
