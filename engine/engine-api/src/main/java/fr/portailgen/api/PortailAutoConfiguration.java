package fr.portailgen.api;

import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaModelJson;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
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

  /**
   * Exécuteur de recherche partagé par tous les contextes (un contexte remplacé ne l'arrête pas) ; arrêté à la
   * fermeture de l'application. Hors candidats par défaut : ne masque pas l'exécuteur de tâches de Spring Boot et ne
   * s'injecte qu'avec le qualificatif {@code portailSearchExecutor}.
   */
  @Bean(destroyMethod = "shutdownNow", defaultCandidate = false)
  ExecutorService portailSearchExecutor(JdbcTemplate jdbc) {
    return SearchService.newExecutor(searchThreads(jdbc.getDataSource()));
  }

  /** Contexte fixe : métamodèle lu au démarrage (un backend client) ; remplaçable par une source à chaud. */
  @Bean
  @ConditionalOnMissingBean
  PortailContextSource portailContextSource(PortailProperties props, JdbcTemplate jdbc,
      @Qualifier("portailSearchExecutor") ExecutorService searchExecutor) {
    MetaModel model = MetaModelJson.read(Path.of(props.getMetamodel()));
    return PortailContextSource.fixed(PortailContext.of(model, jdbc, props.getSchema(), searchExecutor));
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
  RechercheController portailRechercheController(PortailContextSource source) {
    return new RechercheController(source);
  }

  @Bean
  ObjetsController portailObjetsController(PortailContextSource source) {
    return new ObjetsController(source);
  }
}
