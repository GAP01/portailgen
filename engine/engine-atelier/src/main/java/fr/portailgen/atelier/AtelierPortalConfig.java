package fr.portailgen.atelier;

import com.zaxxer.hikari.HikariDataSource;
import fr.portailgen.api.ObjetsController;
import fr.portailgen.api.PortailContextSource;
import fr.portailgen.api.RechercheController;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Câblage de l'atelier : base lue dans le projet ouvert, portail servi sous {@code /api/v1} à partir d'une source
 * remplaçable à chaud (l'auto-configuration d'engine-api, conditionnée par {@code portail.metamodel}, reste inactive).
 */
@Configuration(proxyBeanMethods = false)
public class AtelierPortalConfig {

  /** Fils de recherche partagés par tous les contextes successifs. */
  private static final int SEARCH_THREADS = 8;

  @Bean
  AtelierProject atelierProject(@Value("${atelier.projet}") String dir) {
    return AtelierProject.load(Path.of(dir));
  }

  /** Connexion du projet, en lecture seule : l'atelier ne lit que les données du portail. */
  @Bean(destroyMethod = "close")
  HikariDataSource dataSource(AtelierProject project) {
    HikariDataSource ds = new HikariDataSource();
    ds.setJdbcUrl(project.jdbcUrl());
    ds.setUsername(project.user());
    ds.setPassword(project.password());
    ds.setReadOnly(true);
    ds.setPoolName("atelier");
    return ds;
  }

  @Bean
  JdbcTemplate jdbcTemplate(HikariDataSource ds) {
    return new JdbcTemplate(ds);
  }

  @Bean(destroyMethod = "shutdownNow", defaultCandidate = false)
  ExecutorService atelierSearchExecutor() {
    AtomicInteger n = new AtomicInteger();
    return Executors.newFixedThreadPool(SEARCH_THREADS, r -> {
      Thread t = new Thread(r, "atelier-recherche-" + n.incrementAndGet());
      t.setDaemon(true);
      return t;
    });
  }

  @Bean
  AtelierService atelierService(AtelierProject project, JdbcTemplate jdbc,
      @Qualifier("atelierSearchExecutor") ExecutorService searchExecutor) {
    return new AtelierService(project, jdbc, searchExecutor);
  }

  @Bean
  PortailContextSource portailContextSource(AtelierService service) {
    return service.portal();
  }

  @Bean
  ObjetsController portailObjetsController(PortailContextSource source) {
    return new ObjetsController(source);
  }

  @Bean
  RechercheController portailRechercheController(PortailContextSource source) {
    return new RechercheController(source);
  }
}
