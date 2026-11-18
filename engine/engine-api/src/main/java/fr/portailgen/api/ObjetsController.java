package fr.portailgen.api;

import fr.portailgen.api.dto.FieldValue;
import fr.portailgen.api.dto.LinkRef;
import fr.portailgen.api.dto.ObjectSummary;
import fr.portailgen.api.dto.PageResponse;
import fr.portailgen.api.dto.Relation;
import fr.portailgen.api.dto.RowDetail;
import fr.portailgen.api.dto.RowSummary;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/objets")
public class ObjetsController {

  static final String NOT_FOUND = "Élément introuvable";
  private static final int DEFAULT_SIZE = 20;
  private static final int MAX_SIZE = 100;

  private final MetaModel model;
  private final RowRepository repo;

  public ObjetsController(MetaModel model, RowRepository repo) {
    this.model = model;
    this.repo = repo;
  }

  @ExceptionHandler(UnknownObjectException.class)
  ResponseEntity<Map<String, String>> notFound() {
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", NOT_FOUND));
  }

  private MetaTable table(String name) {
    return model.table(name).orElseThrow(() -> new UnknownObjectException("Table inconnue"));
  }

  private static List<String> decode(String id) {
    try {
      return RowId.decode(id);
    } catch (IllegalArgumentException e) {
      throw new UnknownObjectException("Identifiant invalide");
    }
  }

  private Map<String, Object> load(MetaTable t, String id) {
    return repo.findById(t.name(), decode(id)).orElseThrow(() -> new UnknownObjectException("Ligne absente"));
  }

  /** Valeur JSON : dates ISO-8601, decimaux en chaine, entiers en nombre. */
  static Object json(Object v) {
    if (v == null) {
      return null;
    }
    if (v instanceof java.sql.Timestamp ts) {
      return ts.toLocalDateTime().toString();
    }
    if (v instanceof java.sql.Date d) {
      return d.toLocalDate().toString();
    }
    if (v instanceof BigDecimal b) {
      return b.toPlainString();
    }
    if (v instanceof Number || v instanceof Boolean || v instanceof String) {
      return v;
    }
    return v.toString();
  }

  private static String display(MetaTable t, Map<String, Object> row) {
    List<String> parts = new ArrayList<>();
    for (String c : t.displayColumns()) {
      Object v = json(row.get(c));
      if (v != null) {
        parts.add(v.toString());
      }
    }
    String joined = String.join(" ", parts);
    if (!joined.isBlank()) {
      return joined;
    }
    // Aucune valeur d'affichage : libellé de l'objet + clé, pour que la ligne reste visible et cliquable.
    List<String> key = new ArrayList<>();
    for (String c : t.primaryKey()) {
      Object v = json(row.get(c));
      if (v != null) {
        key.add(v.toString());
      }
    }
    return key.isEmpty() ? t.label() + " (sans clé)" : t.label() + " " + String.join(" ", key);
  }

  private static String idOf(MetaTable t, Map<String, Object> row) {
    if (t.primaryKey().isEmpty()) {
      return null;
    }
    List<Object> key = new ArrayList<>();
    for (String c : t.primaryKey()) {
      key.add(row.get(c));
    }
    return RowId.encode(key);
  }

  private PageResponse<RowSummary> toPage(MetaTable t, Page<Map<String, Object>> p) {
    return new PageResponse<>(
        p.items().stream().map(r -> new RowSummary(idOf(t, r), display(t, r))).toList(), p.page(), p.size(),
        p.total());
  }

  private static int clampPage(int page) {
    return Math.max(page, 0);
  }

  private static int clampSize(int size) {
    return size < 1 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
  }

  @GetMapping
  public List<ObjectSummary> objects() {
    return model.tables().stream()
        .map(t -> new ObjectSummary(t.name(), t.label(), t.name().equals(model.centralTable()),
            !t.primaryKey().isEmpty()))
        .toList();
  }

  @GetMapping("/{table}")
  public PageResponse<RowSummary> list(@PathVariable String table, @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    MetaTable t = table(table);
    return toPage(t, repo.page(t.name(), clampPage(page), clampSize(size)));
  }

  @GetMapping("/{table}/{id}")
  public RowDetail fiche(@PathVariable String table, @PathVariable String id) {
    MetaTable t = table(table);
    Map<String, Object> row = load(t, id);
    Map<String, LinkRef> links = new HashMap<>();
    for (MetaLink l : model.linksFrom(t.name())) {
      LinkRef ref = linkTarget(l, row);
      if (ref != null) {
        links.putIfAbsent(l.fromColumns().get(0), ref);
      }
    }
    List<FieldValue> fields = new ArrayList<>();
    for (MetaColumn c : t.columns()) {
      if (c.hidden()) {
        continue;
      }
      fields.add(new FieldValue(c.name(), c.label(), c.type().name(), json(row.get(c.name())),
          links.get(c.name())));
    }
    return new RowDetail(t.name(), t.label(), idOf(t, row), display(t, row), fields);
  }

  /** Cible navigable d'un lien sortant : null si une valeur est nulle ou si la cible n'est pas adressable. */
  private LinkRef linkTarget(MetaLink l, Map<String, Object> row) {
    MetaTable target = model.table(l.toTable()).orElse(null);
    if (target == null || target.primaryKey().isEmpty() || !target.primaryKey().equals(l.toColumns())) {
      return null;
    }
    List<Object> values = new ArrayList<>();
    for (String c : l.fromColumns()) {
      Object v = row.get(c);
      if (v == null) {
        return null;
      }
      values.add(v);
    }
    return new LinkRef(l.toTable(), RowId.encode(values));
  }

  @GetMapping("/{table}/{id}/relations")
  public List<Relation> relations(@PathVariable String table, @PathVariable String id) {
    MetaTable t = table(table);
    Map<String, Object> row = load(t, id);
    List<String> pk = decode(id);
    List<Relation> parents = new ArrayList<>();
    List<MetaLink> parentLinks = new ArrayList<>();
    for (MetaLink l : model.linksFrom(t.name())) {
      MetaTable target = model.table(l.toTable()).orElse(null);
      if (target == null) {
        continue;
      }
      long count = 0;
      String targetId = null;
      LinkRef ref = linkTarget(l, row);
      if (ref != null && repo.findById(l.toTable(), RowId.decode(ref.id())).isPresent()) {
        count = 1;
        targetId = ref.id();
      }
      parentLinks.add(l);
      parents.add(new Relation(l.id(), "PARENT", target.name(), target.label(), l.kind().name(), count,
          targetId));
    }
    List<Relation> children = new ArrayList<>();
    List<MetaLink> childLinks = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (MetaLink l : model.linksTo(t.name())) {
      MetaTable child = model.table(l.fromTable()).orElse(null);
      if (child == null || !seen.add(l.id())) {
        continue;
      }
      childLinks.add(l);
      children.add(new Relation(l.id(), "CHILDREN", child.name(), child.label(), l.kind().name(),
          repo.countChildren(t.name(), pk, l.id()), null));
    }
    parents = disambiguate(parents, parentLinks);
    children = disambiguate(children, childLinks);
    Comparator<Relation> byLabel = Comparator.comparing(Relation::label, String.CASE_INSENSITIVE_ORDER);
    parents.sort(byLabel);
    children.sort(byLabel);
    List<Relation> all = new ArrayList<>(parents);
    all.addAll(children);
    return all;
  }

  /**
   * Même objet présent plusieurs fois dans un sens, ou lien vers soi-même : le libellé précise la colonne du
   * lien, « Personne (Conjoint ou partenaire) ».
   */
  private List<Relation> disambiguate(List<Relation> relations, List<MetaLink> links) {
    Map<String, Integer> perTable = new HashMap<>();
    for (Relation r : relations) {
      perTable.merge(r.table(), 1, Integer::sum);
    }
    List<Relation> out = new ArrayList<>();
    for (int i = 0; i < relations.size(); i++) {
      Relation r = relations.get(i);
      MetaLink l = links.get(i);
      if (perTable.get(r.table()) > 1 || l.fromTable().equals(l.toTable())) {
        String col = l.fromColumns().get(0);
        String colLabel = model.table(l.fromTable()).flatMap(ft -> ft.columns().stream()
            .filter(c -> c.name().equals(col)).findFirst()).map(MetaColumn::label).orElse(col);
        r = new Relation(r.linkId(), r.direction(), r.table(), r.label() + " (" + colLabel + ")", r.kind(),
            r.count(), r.id());
      }
      out.add(r);
    }
    return out;
  }

  @GetMapping("/{table}/{id}/relations/{linkId}")
  public PageResponse<RowSummary> children(@PathVariable String table, @PathVariable String id,
      @PathVariable String linkId, @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    MetaTable t = table(table);
    load(t, id);
    MetaLink l = model.links().stream().filter(x -> x.id().equals(linkId)).findFirst()
        .orElseThrow(() -> new UnknownObjectException("Lien inconnu"));
    MetaTable child = table(l.fromTable());
    return toPage(child, repo.children(t.name(), decode(id), linkId, clampPage(page), clampSize(size)));
  }
}
