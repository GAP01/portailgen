package fr.portailgen.api;

import fr.portailgen.core.model.MetaModel;
import java.util.concurrent.ExecutorService;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Tout ce qui dépend du métamodèle servi : un contexte est immuable ; servir un autre métamodèle, c'est remplacer le
 * contexte entier (voir {@link PortailContextSource}).
 */
public record PortailContext(MetaModel model, RowRepository repo, TablePages pages, SearchService search) {

  /** Contexte complet sur la base donnée ; la recherche utilise l'exécuteur partagé, qu'elle n'arrête jamais. */
  public static PortailContext of(MetaModel m, JdbcTemplate jdbc, String schema, ExecutorService searchExecutor) {
    RowRepository repo = new RowRepository(jdbc, m, schema, PortailAutoConfiguration.SEARCH_TIMEOUT);
    TablePages pages = new TablePages(m);
    return new PortailContext(m, repo, pages,
        new SearchService(m, repo, pages, PortailAutoConfiguration.SEARCH_TIMEOUT, searchExecutor));
  }
}
