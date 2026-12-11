package fr.portailgen.atelier;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Projet client ouvert dans l'atelier : dossier {@code clients/<nom>} ; la racine du dépôt ({@code dir/../..}) sert de
 * base aux chemins relatifs d'{@code atelier.json}. La connexion à la base est lue dans
 * {@code backend/src/main/resources/application.yml} du projet.
 */
public record AtelierProject(Path dir, Path root, String jdbcUrl, String user, String password, String schema,
    AtelierSource source) {

  private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

  /** Contenu d'{@code atelier.json}. */
  record AtelierFile(AtelierSource source) {
  }

  public static AtelierProject load(Path dir) {
    Path d = dir.toAbsolutePath().normalize();
    if (!Files.isDirectory(d)) {
      throw new IllegalArgumentException("Projet introuvable : " + d);
    }
    Path root = d.getParent() == null || d.getParent().getParent() == null ? d : d.getParent().getParent();
    Path yml = d.resolve("backend/src/main/resources/application.yml");
    if (!Files.isRegularFile(yml)) {
      throw new IllegalArgumentException("Configuration du backend introuvable : " + yml);
    }
    Map<String, Object> conf;
    try (Reader r = Files.newBufferedReader(yml)) {
      conf = new Yaml().load(r);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    String url = string(conf, "spring", "datasource", "url");
    if (url == null) {
      throw new IllegalArgumentException("spring.datasource.url absent de " + yml);
    }
    AtelierSource source = null;
    Path atelier = d.resolve("atelier.json");
    if (Files.isRegularFile(atelier)) {
      try {
        source = JSON.readValue(atelier.toFile(), AtelierFile.class).source();
      } catch (RuntimeException e) {
        throw new IllegalArgumentException("Fichier atelier.json invalide (" + atelier + ") : " + e.getMessage(), e);
      }
    }
    return new AtelierProject(d, root, url, string(conf, "spring", "datasource", "username"),
        string(conf, "spring", "datasource", "password"), string(conf, "portail", "schema"), source);
  }

  /** Sans le mot de passe. */
  @Override
  public String toString() {
    return "AtelierProject[" + dir + ", " + jdbcUrl + ", " + user + ", schema=" + schema + ", " + source + "]";
  }

  public String name() {
    return dir.getFileName().toString();
  }

  public Path overrides() {
    return dir.resolve("overrides.json");
  }

  public Path metamodel() {
    return dir.resolve("metamodel.json");
  }

  /** Chemin d'une source fichier, relatif à la racine du dépôt (ou absolu). */
  public Path resolve(String path) {
    return root.resolve(path).normalize();
  }

  /** Retient la source dans {@code atelier.json} (sans mot de passe) ; renvoie le projet mis à jour. */
  AtelierProject withSource(AtelierSource s) {
    if (s.equals(source)) {
      return this;
    }
    JSON.writeValue(dir.resolve("atelier.json").toFile(), new AtelierFile(s));
    return new AtelierProject(dir, root, jdbcUrl, user, password, schema, s);
  }

  @SuppressWarnings("unchecked")
  private static String string(Map<String, Object> conf, String... keys) {
    Object cur = conf;
    for (String k : keys) {
      if (!(cur instanceof Map<?, ?> m)) {
        return null;
      }
      cur = ((Map<String, Object>) m).get(k);
    }
    return cur == null ? null : String.valueOf(cur);
  }
}
