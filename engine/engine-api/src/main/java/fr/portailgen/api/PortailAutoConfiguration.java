package fr.portailgen.api;

import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaModelJson;
import java.nio.file.Path;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

@AutoConfiguration(afterName = "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration")
@ConditionalOnProperty("portail.metamodel")
@EnableConfigurationProperties(PortailProperties.class)
public class PortailAutoConfiguration {

  /** Délai par table pour la recherche, aussi appliqué comme délai d'exécution JDBC des requêtes de recherche. */
  static final java.time.Duration SEARCH_TIMEOUT = java.time.Duration.ofMillis(1500);

  @Bean
  MetaModel portailMetaModel(PortailProperties props) {
    return MetaModelJson.read(Path.of(props.getMetamodel()));
  }

  @Bean
  RowRepository portailRowRepository(JdbcTemplate jdbc, MetaModel model, PortailProperties props) {
    return new RowRepository(jdbc, model, props.getSchema(), SEARCH_TIMEOUT);
  }

  @Bean
  TablePages portailTablePages(MetaModel model) {
    return new TablePages(model);
  }

  @Bean
  SearchService portailSearchService(MetaModel model, RowRepository repo, TablePages pages, JdbcTemplate jdbc) {
    return new SearchService(model, repo, pages, SEARCH_TIMEOUT, searchThreads(jdbc.getDataSource()));
  }

  /**
   * Fils de recherche : taille du pool Hikari moins 2 (connexions laissées aux fiches et listes), entre 1 et 16 ; pool
   * inconnu : valeur par défaut.
   */
  static int searchThreads(javax.sql.DataSource ds) {
    try {
      if (ds != null && ds.isWrapperFor(com.zaxxer.hikari.HikariDataSource.class)) {
        int max = ds.unwrap(com.zaxxer.hikari.HikariDataSource.class).getMaximumPoolSize();
        return Math.max(1, Math.min(max - 2, SearchService.MAX_THREADS));
      }
    } catch (java.sql.SQLException e) {
      // pool non identifiable : valeur par défaut
    }
    return SearchService.DEFAULT_THREADS;
  }

  @Bean
  RechercheController portailRechercheController(SearchService service) {
    return new RechercheController(service);
  }

  @Bean
  ObjetsController portailObjetsController(MetaModel model, RowRepository repo, TablePages pages) {
    return new ObjetsController(model, repo, pages);
  }
}
