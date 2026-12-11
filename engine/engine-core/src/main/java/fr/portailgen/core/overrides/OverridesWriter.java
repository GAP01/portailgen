package fr.portailgen.core.overrides;

import com.fasterxml.jackson.annotation.JsonInclude;
import fr.portailgen.core.io.AtomicFiles;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Écrit {@code overrides.json} : JSON indenté (fins de ligne LF, {@code "clé": valeur}, quel que soit le système, pour
 * des différences minimales), champs null omis, remplacement atomique du fichier.
 */
public final class OverridesWriter {

  private static final JsonMapper MAPPER = JsonMapper.builder()
      .disable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
      .changeDefaultPropertyInclusion(i -> i.withValueInclusion(JsonInclude.Include.NON_NULL))
      .build();

  private static final ObjectWriter WRITER = MAPPER.writer().with(new DefaultPrettyPrinter(
      Separators.createDefaultInstance().withObjectNameValueSpacing(Separators.Spacing.AFTER))
      .withObjectIndenter(new DefaultIndenter("  ", "\n")));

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
      Files.writeString(tmp, WRITER.writeValueAsString(tree) + "\n");
      AtomicFiles.replace(tmp, file);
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
}
