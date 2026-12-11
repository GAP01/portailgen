package fr.portailgen.core.overrides;

import fr.portailgen.core.model.LinkKind;
import fr.portailgen.core.model.MetaBadge;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Corrections manuelles d'un administrateur (fichier {@code overrides.json}), réappliquées à chaque analyse. */
public record Overrides(String centralTable, Map<String, TableOverride> tables,
    Map<String, LinkOverride> links, List<ExtraLink> extraLinks, List<String> removedLinks,
    List<ShortcutOverride> shortcuts, List<String> entryPoints) {

  private static final JsonMapper MAPPER = JsonMapper.builder()
      .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  public Overrides {
    tables = tables == null ? Map.of() : tables;
    links = links == null ? Map.of() : links;
    extraLinks = extraLinks == null ? List.of() : extraLinks;
    removedLinks = removedLinks == null ? List.of() : removedLinks;
    shortcuts = shortcuts == null ? List.of() : shortcuts;
  }

  public Overrides(String centralTable, Map<String, TableOverride> tables, Map<String, LinkOverride> links,
      List<ExtraLink> extraLinks, List<String> removedLinks, List<ShortcutOverride> shortcuts) {
    this(centralTable, tables, links, extraLinks, removedLinks, shortcuts, null);
  }

  public Overrides(String centralTable, Map<String, TableOverride> tables, Map<String, LinkOverride> links,
      List<ExtraLink> extraLinks, List<String> removedLinks) {
    this(centralTable, tables, links, extraLinks, removedLinks, null, null);
  }

  /** Valeur null = non corrigé ; {@code searchColumns: []} exclut la table de la recherche. */
  public record TableOverride(String label, List<String> displayColumns, Map<String, ColumnOverride> columns,
      List<String> listColumns, List<String> searchColumns, MetaBadge badge, SeedOverride seed) {
    public TableOverride {
      columns = columns == null ? Map.of() : columns;
    }

    public TableOverride(String label, List<String> displayColumns, Map<String, ColumnOverride> columns,
        List<String> listColumns, List<String> searchColumns, MetaBadge badge) {
      this(label, displayColumns, columns, listColumns, searchColumns, badge, null);
    }
  }

  /**
   * {@code fake} : valeur de {@code MetaSeedHints.FAKES} ; {@code fakeValues} seul vaut {@code fake: "code"} ;
   * avec {@code fake: "dateFin"}, {@code fakeValues[0]} nomme la colonne de date de début ;
   * {@code codes} : transcodage valeur → libellé (ordre conservé), null si absent.
   */
  public record ColumnOverride(String label, Boolean hidden, String fake, List<String> fakeValues,
      Map<String, String> codes) {
    public ColumnOverride(String label, Boolean hidden, String fake, List<String> fakeValues) {
      this(label, hidden, fake, fakeValues, null);
    }

    public ColumnOverride(String label, Boolean hidden) {
      this(label, hidden, null, null, null);
    }
  }

  /** Réglage du générateur : colonne du lien principal et nombre minimal de lignes par parent. */
  public record SeedOverride(String mainParent, Integer minPerParent) {
  }

  public record ShortcutOverride(String table, String via, String fromColumn, String toColumn, String label,
      List<String> viaColumns) {
    public ShortcutOverride {
      viaColumns = viaColumns == null ? List.of() : viaColumns;
    }
  }

  public record LinkOverride(LinkKind kind) {
  }

  public record ExtraLink(String fromTable, List<String> fromColumns, String toTable,
      List<String> toColumns, LinkKind kind) {
    public ExtraLink {
      fromColumns = fromColumns == null ? List.of() : fromColumns;
      toColumns = toColumns == null ? List.of() : toColumns;
    }
  }

  public static Overrides empty() {
    return new Overrides(null, null, null, null, null, null, null);
  }

  /** Fichier absent → corrections vides ; toute section absente → vide. */
  public static Overrides read(Path file) {
    if (!Files.exists(file)) {
      return empty();
    }
    Overrides o = MAPPER.readValue(file.toFile(), Overrides.class);
    return o == null ? empty() : o;
  }
}
