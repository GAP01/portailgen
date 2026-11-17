package fr.portailgen.core.model;

import java.nio.file.Path;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Lecture/écriture JSON du métamodèle (indenté, ordre des champs stable). */
public final class MetaModelJson {

  private static final JsonMapper MAPPER = JsonMapper.builder()
      .enable(SerializationFeature.INDENT_OUTPUT)
      .build();

  private MetaModelJson() {
  }

  public static void write(MetaModel model, Path file) {
    MAPPER.writeValue(file.toFile(), model);
  }

  public static MetaModel read(Path file) {
    return MAPPER.readValue(file.toFile(), MetaModel.class);
  }
}
