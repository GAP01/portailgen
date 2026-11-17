package fr.portailgen.core.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Lecture/écriture JSON du métamodèle (indenté, ordre des champs stable). */
public final class MetaModelJson {

  private static final ObjectMapper MAPPER = new ObjectMapper()
      .enable(SerializationFeature.INDENT_OUTPUT);

  private MetaModelJson() {
  }

  public static void write(MetaModel model, Path file) {
    try {
      MAPPER.writeValue(file.toFile(), model);
    } catch (IOException e) {
      throw new UncheckedIOException("Écriture impossible : " + file, e);
    }
  }

  public static MetaModel read(Path file) {
    try {
      return MAPPER.readValue(file.toFile(), MetaModel.class);
    } catch (IOException e) {
      throw new UncheckedIOException("Lecture impossible : " + file, e);
    }
  }
}
