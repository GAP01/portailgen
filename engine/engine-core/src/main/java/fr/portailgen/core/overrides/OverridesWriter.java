package fr.portailgen.core.overrides;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Écrit {@code overrides.json} : JSON indenté, champs null omis, remplacement atomique du fichier. */
public final class OverridesWriter {

  private static final JsonMapper MAPPER = JsonMapper.builder()
      .enable(SerializationFeature.INDENT_OUTPUT)
      .disable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
      .changeDefaultPropertyInclusion(i -> i.withValueInclusion(JsonInclude.Include.NON_NULL))
      .build();

  private OverridesWriter() {
  }

  private static final java.util.List<String> ROOT_SECTIONS =
      java.util.List.of("tables", "links", "extraLinks", "removedLinks", "shortcuts");

  /**
   * Les collections vides sont conservées ({@code searchColumns: []} a un sens), sauf les sections racine, que
   * la lecture normalise depuis null : leur omission est sans perte.
   */
  public static void write(Overrides o, Path file) {
    Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
    try {
      Path dir = file.toAbsolutePath().getParent();
      if (dir != null) {
        Files.createDirectories(dir);
      }
      tools.jackson.databind.node.ObjectNode tree = (tools.jackson.databind.node.ObjectNode) MAPPER.valueToTree(o);
      for (String section : ROOT_SECTIONS) {
        tools.jackson.databind.JsonNode n = tree.get(section);
        if (n != null && n.isContainer() && n.size() == 0) {
          tree.remove(section);
        }
      }
      Files.writeString(tmp, MAPPER.writeValueAsString(tree) + System.lineSeparator());
      move(tmp, file);
    } catch (IOException | RuntimeException e) {
      try {
        Files.deleteIfExists(tmp);
      } catch (IOException suppressed) {
        e.addSuppressed(suppressed);
      }
      if (e instanceof IOException io) {
        throw new UncheckedIOException(io);
      }
      throw (RuntimeException) e;
    }
  }

  /** Un verrou passager (OneDrive, éditeur) donne AccessDenied : une seconde tentative après 200 ms. */
  private static void move(Path tmp, Path file) throws IOException {
    try {
      Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } catch (java.nio.file.AccessDeniedException first) {
      try {
        Thread.sleep(200);
      } catch (InterruptedException ie) {
        Thread.currentThread().interrupt();
        throw first;
      }
      Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
  }
}
