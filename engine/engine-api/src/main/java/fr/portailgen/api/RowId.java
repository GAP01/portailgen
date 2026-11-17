package fr.portailgen.api;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/** Identifiant opaque d'une ligne : base64url (sans remplissage) d'un tableau JSON de chaines. */
public final class RowId {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private RowId() {
  }

  public static String encode(List<Object> pkValues) {
    List<String> strings = new ArrayList<>();
    for (Object v : pkValues) {
      if (v == null) {
        throw new IllegalArgumentException("valeur de cle nulle");
      }
      strings.add(stringify(v));
    }
    byte[] json = MAPPER.writeValueAsString(strings).getBytes(StandardCharsets.UTF_8);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
  }

  /** Chaine canonique d'une valeur de cle (dates et horodatages au format ISO). */
  static String stringify(Object v) {
    if (v instanceof java.sql.Timestamp ts) {
      return ts.toLocalDateTime().toString();
    }
    if (v instanceof java.sql.Date d) {
      return d.toLocalDate().toString();
    }
    return v.toString();
  }

  public static List<String> decode(String id) {
    if (id == null || id.isEmpty()) {
      throw new IllegalArgumentException("identifiant vide");
    }
    try {
      byte[] json = Base64.getUrlDecoder().decode(id);
      String[] values = MAPPER.readValue(new String(json, StandardCharsets.UTF_8), String[].class);
      if (values == null || values.length == 0) {
        throw new IllegalArgumentException("identifiant invalide");
      }
      List<String> out = new ArrayList<>();
      for (String v : values) {
        if (v == null) {
          throw new IllegalArgumentException("identifiant invalide");
        }
        out.add(v);
      }
      return out;
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("identifiant invalide", e);
    }
  }
}
