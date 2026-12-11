package fr.portailgen.atelier;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * L'atelier écrit des fichiers sans authentification : il n'accepte que des requêtes locales. Refus (403) d'une requête
 * dont l'en-tête {@code Origin} n'est pas l'interface de l'atelier (Vite 5190 ou serveur 8090), ou dont l'hôte
 * ({@code Host}) n'est pas {@code localhost} / {@code 127.0.0.1} (parade au rebond DNS).
 */
public class LocalOriginFilter extends OncePerRequestFilter {

  static final Set<String> ORIGINS = Set.of("http://localhost:5190", "http://127.0.0.1:5190",
      "http://localhost:8090", "http://127.0.0.1:8090");
  private static final Set<String> HOSTS = Set.of("localhost", "127.0.0.1");

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    String origin = req.getHeader("Origin");
    if (origin != null && !ORIGINS.contains(origin)) {
      refuse(res, "Origine refusée (" + origin + ") : l'atelier n'accepte que les requêtes de sa propre interface.");
      return;
    }
    String host = req.getServerName(); // tiré de l'en-tête Host, sans le port
    if (host == null || !HOSTS.contains(host.toLowerCase(java.util.Locale.ROOT))) {
      refuse(res, "Hôte refusé : l'atelier n'est accessible que par localhost ou 127.0.0.1.");
      return;
    }
    chain.doFilter(req, res);
  }

  private static void refuse(HttpServletResponse res, String message) throws IOException {
    res.setStatus(HttpServletResponse.SC_FORBIDDEN);
    res.setContentType("application/json");
    res.setCharacterEncoding(StandardCharsets.UTF_8.name());
    String json = "{\"message\":\"" + message.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}";
    res.getWriter().write(json);
  }

  /** Enregistrement sur l'API de l'atelier et le portail servi. */
  @Configuration(proxyBeanMethods = false)
  static class Registration {
    @Bean
    FilterRegistrationBean<LocalOriginFilter> localOriginFilter() {
      FilterRegistrationBean<LocalOriginFilter> r = new FilterRegistrationBean<>(new LocalOriginFilter());
      r.addUrlPatterns("/atelier/*", "/api/*");
      return r;
    }
  }
}
