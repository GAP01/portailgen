package fr.portailgen.api;

import fr.portailgen.api.dto.LinkRef;
import fr.portailgen.api.dto.RowSummary;
import fr.portailgen.api.dto.SearchGroup;
import fr.portailgen.api.dto.SearchResponse;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import fr.portailgen.core.search.SearchNormalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Recherche parallèle dans tous les objets interrogeables. Chaque table a son délai, compté dès que sa requête démarre
 * (l'attente dans la file ne le consomme pas) ; la réponse entière reste bornée au délai par table plus une petite
 * marge, même si des requêtes n'ont pas pu démarrer.
 */
public class SearchService implements AutoCloseable {

  private static final Logger LOG = LoggerFactory.getLogger(SearchService.class);
  /** Fils par défaut : de quoi servir plusieurs recherches simultanées sans que l'une affame l'autre. */
  static final int DEFAULT_THREADS = 8;
  static final int MAX_THREADS = 16;
  static final int MAX_TERMS = 10;
  /** Intervalle de contrôle d'une requête pas encore démarrée. */
  private static final long POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(10);

  private final MetaModel model;
  private final RowRepository repo;
  private final TablePages pages;
  private final Duration perTableTimeout;
  private final ExecutorService executor;
  /** Vrai si l'exécuteur a été créé par ce service (et doit donc être arrêté par lui). */
  private final boolean ownsExecutor;

  public SearchService(MetaModel model, RowRepository repo, TablePages pages, Duration perTableTimeout) {
    this(model, repo, pages, perTableTimeout, DEFAULT_THREADS);
  }

  /** threads : requêtes de recherche simultanées au plus (borné à 1..16) ; à garder sous la taille du pool JDBC. */
  public SearchService(MetaModel model, RowRepository repo, TablePages pages, Duration perTableTimeout,
      int threads) {
    this(model, repo, pages, perTableTimeout, newExecutor(threads), true);
  }

  /** Exécuteur partagé entre contextes : ce service ne l'arrête jamais (son propriétaire le fait à l'arrêt). */
  public SearchService(MetaModel model, RowRepository repo, TablePages pages, Duration perTableTimeout,
      ExecutorService shared) {
    this(model, repo, pages, perTableTimeout, shared, false);
  }

  private SearchService(MetaModel model, RowRepository repo, TablePages pages, Duration perTableTimeout,
      ExecutorService executor, boolean ownsExecutor) {
    this.model = model;
    this.repo = repo;
    this.pages = pages;
    this.perTableTimeout = perTableTimeout;
    this.executor = executor;
    this.ownsExecutor = ownsExecutor;
  }

  /** Pool de fils de recherche (démons) : threads borné à 1..16. */
  static ExecutorService newExecutor(int threads) {
    return Executors.newFixedThreadPool(Math.max(1, Math.min(threads, MAX_THREADS)), r -> {
      Thread t = new Thread(r, "portail-recherche");
      t.setDaemon(true);
      return t;
    });
  }

  /** Arrête l'exécuteur s'il appartient à ce service ; un exécuteur partagé n'est pas touché. */
  @Override
  public void close() {
    if (ownsExecutor) {
      executor.shutdownNow();
    }
  }

  private record Hit(MetaTable table, Page<Map<String, Object>> page, boolean incomplete) {
  }

  /** Marge globale au-delà du délai par table : un cinquième de celui-ci (300 ms pour 1,5 s). */
  private long globalBudgetNanos() {
    return perTableTimeout.toNanos() + perTableTimeout.toNanos() / 5;
  }

  /**
   * Résultat d'une requête : attend jusqu'à son délai propre (démarrage + délai par table) sans dépasser l'échéance
   * globale. TimeoutException si l'un des deux est atteint.
   */
  private static <T> T await(Future<T> f, AtomicLong started, long perTable, long globalDeadline)
      throws InterruptedException, ExecutionException, TimeoutException {
    while (true) {
      long now = System.nanoTime();
      long start = started.get();
      long until = start == 0 ? globalDeadline : Math.min(globalDeadline, start + perTable);
      long wait = until - now;
      if (wait <= 0) {
        if (f.isDone()) {
          return f.get();
        }
        throw new TimeoutException();
      }
      try {
        return f.get(start == 0 ? Math.min(wait, POLL_NANOS) : wait, TimeUnit.NANOSECONDS);
      } catch (TimeoutException e) {
        // pas encore démarrée, ou délai atteint : réévalué au tour suivant
      }
    }
  }

  /** q déjà validé (au moins 2 caractères après trim) ; perType déjà borné. */
  public SearchResponse search(String q, int perType) {
    String query = q.trim();
    List<String> terms = Arrays.stream(query.split("\\s+")).filter(s -> !s.isEmpty()).limit(MAX_TERMS).toList();
    List<MetaTable> tables = model.tables().stream().filter(t -> model.isEntryPoint(t.name()) && !t.searchColumns().isEmpty()).toList();

    long perTable = perTableTimeout.toNanos();
    long globalDeadline = System.nanoTime() + globalBudgetNanos();
    List<Future<Page<Map<String, Object>>>> futures = new ArrayList<>();
    List<AtomicLong> starts = new ArrayList<>();
    for (MetaTable t : tables) {
      AtomicLong started = new AtomicLong();
      starts.add(started);
      futures.add(executor.submit(() -> {
        started.set(System.nanoTime() | 1); // jamais 0 : 0 signifie « pas encore démarrée »
        return repo.search(t.name(), terms, 0, perType);
      }));
    }

    List<Hit> hits = new ArrayList<>();
    boolean interrupted = false;
    for (int i = 0; i < tables.size(); i++) {
      MetaTable t = tables.get(i);
      Future<Page<Map<String, Object>>> f = futures.get(i);
      if (interrupted) {
        f.cancel(true);
        hits.add(new Hit(t, null, true));
        continue;
      }
      try {
        hits.add(new Hit(t, await(f, starts.get(i), perTable, globalDeadline), false));
      } catch (TimeoutException e) {
        f.cancel(true);
        LOG.warn("Recherche trop lente sur la table {} : résultats incomplets", t.name());
        hits.add(new Hit(t, null, true));
      } catch (ExecutionException | CancellationException e) {
        LOG.warn("Recherche impossible sur la table {} : {}", t.name(), String.valueOf(e.getCause()));
        hits.add(new Hit(t, null, true));
      } catch (InterruptedException e) {
        interrupted = true;
        f.cancel(true);
        hits.add(new Hit(t, null, true));
      }
    }
    if (interrupted) {
      Thread.currentThread().interrupt();
    }

    String central = model.centralTable();
    List<Hit> kept = hits.stream().filter(h -> h.incomplete() || h.page().total() > 0)
        .sorted(Comparator.comparing((Hit h) -> !h.table().name().equals(central))
            .thenComparing(h -> h.table().label(), TablePages.LABEL_ORDER))
        .toList();

    List<SearchGroup> groups = new ArrayList<>();
    for (Hit h : kept) {
      if (h.incomplete()) {
        groups.add(new SearchGroup(h.table().name(), h.table().label(), 0, true, pages.columns(h.table()),
            List.of()));
      } else {
        List<RowSummary> items = h.page().items().stream().map(r -> pages.summary(h.table(), r)).toList();
        groups.add(new SearchGroup(h.table().name(), h.table().label(), h.page().total(), false,
            pages.columns(h.table()), items));
      }
    }
    return new SearchResponse(query, groups, kept.stream().anyMatch(Hit::incomplete) ? null : direct(kept, query));
  }

  /** Ligne unique au total, sinon unique ligne dont la clé à une seule colonne égale la saisie normalisée. */
  private static LinkRef direct(List<Hit> hits, String query) {
    long total = hits.stream().mapToLong(h -> h.page().total()).sum();
    if (total == 1) {
      for (Hit h : hits) {
        if (!h.page().items().isEmpty() && !h.table().primaryKey().isEmpty()) {
          return new LinkRef(h.table().name(), TablePages.idOf(h.table(), h.page().items().get(0)));
        }
      }
      return null;
    }
    String wanted = SearchNormalizer.normalize(query);
    LinkRef found = null;
    for (Hit h : hits) {
      MetaTable t = h.table();
      if (t.primaryKey().size() != 1) {
        continue;
      }
      for (Map<String, Object> row : h.page().items()) {
        Object v = TablePages.json(row.get(t.primaryKey().get(0)));
        if (v != null && SearchNormalizer.normalize(v.toString()).equals(wanted)) {
          if (found != null) {
            return null;
          }
          found = new LinkRef(t.name(), TablePages.idOf(t, row));
        }
      }
    }
    return found;
  }
}
