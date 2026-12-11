package fr.portailgen.api;

import fr.portailgen.api.dto.FieldValue;
import fr.portailgen.api.dto.LinkRef;
import fr.portailgen.api.dto.ObjectSummary;
import fr.portailgen.api.dto.Relation;
import fr.portailgen.api.dto.RowDetail;
import fr.portailgen.api.dto.TablePage;
import fr.portailgen.api.dto.BadgeValue;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaShortcut;
import fr.portailgen.core.model.MetaTable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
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

  private static final Logger LOG = LoggerFactory.getLogger(ObjetsController.class);

  private final PortailContextSource source;
  /** Comptages mis en cache pour un contexte donné ; un autre contexte repart d'un cache vide. */
  private volatile Counts counts;

  private record Counts(PortailContext ctx, Map<String, Long> byTable) {
  }

  public ObjetsController(PortailContextSource source) {
    this.source = source;
  }

  private Map<String, Long> countsOf(PortailContext ctx) {
    Counts c = counts;
    if (c == null || c.ctx() != ctx) {
      c = new Counts(ctx, new ConcurrentHashMap<>());
      counts = c;
    }
    return c.byTable();
  }

  /** Nombre de lignes mis en cache ; null si le comptage échoue (l'échec n'est pas mis en cache). */
  private Long count(PortailContext ctx, String table) {
    Map<String, Long> cache = countsOf(ctx);
    Long cached = cache.get(table);
    if (cached != null) {
      return cached;
    }
    try {
      long n = ctx.repo().countAll(table);
      cache.put(table, n);
      return n;
    } catch (DataAccessException e) {
      LOG.warn("Comptage impossible pour la table {} : {}", table, e.getMessage());
      return null;
    }
  }

  @ExceptionHandler(UnknownObjectException.class)
  ResponseEntity<Map<String, String>> notFound() {
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", NOT_FOUND));
  }

  private static MetaTable table(PortailContext ctx, String name) {
    return ctx.model().table(name).orElseThrow(() -> new UnknownObjectException("Table inconnue"));
  }

  private static List<String> decode(String id) {
    try {
      return RowId.decode(id);
    } catch (IllegalArgumentException e) {
      throw new UnknownObjectException("Identifiant invalide");
    }
  }

  private static Map<String, Object> load(PortailContext ctx, MetaTable t, String id) {
    return ctx.repo().findById(t.name(), decode(id)).orElseThrow(() -> new UnknownObjectException("Ligne absente"));
  }

  private static int clampPage(int page) {
    return Math.max(page, 0);
  }

  private static int clampSize(int size) {
    return size < 1 ? DEFAULT_SIZE : Math.min(size, MAX_SIZE);
  }

  @GetMapping
  public List<ObjectSummary> objects() {
    PortailContext ctx = source.current();
    String central = ctx.model().centralTable();
    return ctx.model().tables().stream()
        .map(t -> new ObjectSummary(t.name(), t.label(), t.name().equals(central), !t.primaryKey().isEmpty(),
            ctx.model().isEntryPoint(t.name()), count(ctx, t.name())))
        .sorted(Comparator.comparing(ObjectSummary::entryPoint).reversed()
            .thenComparing(s -> entryRank(ctx.model(), s))
            .thenComparing(Comparator.comparing(ObjectSummary::central).reversed())
            .thenComparing(ObjectSummary::label, TablePages.LABEL_ORDER))
        .toList();
  }

  /** Rang dans la liste explicite des points d'entrée ; 0 pour tous si la liste est vide. */
  private static int entryRank(MetaModel model, ObjectSummary s) {
    int i = model.entryPoints().indexOf(s.name());
    return i < 0 ? 0 : i;
  }

  @GetMapping("/{table}")
  public TablePage list(@PathVariable String table, @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size, @RequestParam(required = false) String q) {
    PortailContext ctx = source.current();
    RowRepository repo = ctx.repo();
    TablePages pages = ctx.pages();
    MetaTable t = table(ctx, table);
    String query = q == null ? "" : q.trim();
    if (query.length() < 2) {
      return pages.page(t, repo.page(t.name(), clampPage(page), clampSize(size)));
    }
    List<String> terms = Arrays.stream(query.split("\\s+")).limit(SearchService.MAX_TERMS).toList();
    return pages.page(t, repo.search(t.name(), terms, clampPage(page), clampSize(size)));
  }

  @GetMapping("/{table}/{id}")
  public RowDetail fiche(@PathVariable String table, @PathVariable String id) {
    PortailContext ctx = source.current();
    MetaTable t = table(ctx, table);
    Map<String, Object> row = load(ctx, t, id);
    Map<String, LinkRef> links = withLabels(ctx, ctx.pages().outgoingLinks(t, row));
    List<FieldValue> fields = new ArrayList<>();
    for (MetaColumn c : t.columns()) {
      if (c.hidden()) {
        continue;
      }
      fields.add(new FieldValue(c.name(), c.label(), c.type().name(), TablePages.json(row.get(c.name())),
          c.codeLabel(row.get(c.name())), links.get(c.name())));
    }
    BadgeValue badge = null;
    if (t.badge() != null && row.get(t.badge().column()) != null) {
      MetaColumn bc = t.columns().stream().filter(c -> c.name().equals(t.badge().column())).findFirst()
          .orElseThrow();
      badge = new BadgeValue(t.badge().text(), TablePages.json(row.get(bc.name())), bc.type().name());
    }
    return new RowDetail(t.name(), t.label(), TablePages.idOf(t, row), TablePages.display(t, row), fields, badge);
  }

  /**
   * Ajoute à chaque lien sortant le libellé d'affichage de la ligne cible (une lecture par clé primaire par lien).
   * Ligne cible absente ou illisible : lien sans libellé, jamais une erreur.
   */
  private static Map<String, LinkRef> withLabels(PortailContext ctx, Map<String, LinkRef> links) {
    Map<String, LinkRef> out = new HashMap<>();
    for (Map.Entry<String, LinkRef> e : links.entrySet()) {
      LinkRef ref = e.getValue();
      String label = null;
      try {
        MetaTable target = ctx.model().table(ref.table()).orElse(null);
        if (target != null) {
          label = ctx.repo().findById(target.name(), RowId.decode(ref.id())).map(r -> TablePages.display(target, r))
              .orElse(null);
        }
      } catch (DataAccessException | IllegalArgumentException ex) {
        LOG.warn("Libellé du lien {} -> {} indisponible : {}", e.getKey(), ref.table(), ex.getMessage());
      }
      out.put(e.getKey(), new LinkRef(ref.table(), ref.id(), label));
    }
    return out;
  }

  @GetMapping("/{table}/{id}/relations")
  public List<Relation> relations(@PathVariable String table, @PathVariable String id) {
    PortailContext ctx = source.current();
    MetaModel model = ctx.model();
    RowRepository repo = ctx.repo();
    TablePages pages = ctx.pages();
    MetaTable t = table(ctx, table);
    Map<String, Object> row = load(ctx, t, id);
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
      LinkRef ref = pages.linkTarget(l, row);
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
    List<MetaShortcut> shortcuts = model.shortcutsFrom(t.name());
    for (MetaLink l : model.linksTo(t.name())) {
      MetaTable child = model.table(l.fromTable()).orElse(null);
      if (child == null || !seen.add(l.id()) || replacedByShortcut(shortcuts, l)) {
        continue;
      }
      childLinks.add(l);
      children.add(new Relation(l.id(), "CHILDREN", child.name(), child.label(), l.kind().name(),
          repo.countChildren(t.name(), pk, l.id()), null));
    }
    parents = disambiguate(model, parents, parentLinks);
    children = disambiguate(model, children, childLinks);
    Comparator<Relation> byLabel = Comparator.comparing(Relation::label, TablePages.LABEL_ORDER);
    parents.sort(byLabel);
    children.sort(byLabel);
    List<Relation> all = new ArrayList<>();
    for (MetaShortcut s : shortcuts.stream()
        .sorted(Comparator.comparing(MetaShortcut::label, TablePages.LABEL_ORDER)).toList()) {
      all.add(new Relation(s.id(), "SHORTCUT", s.targetTable(), s.label(), "SHORTCUT",
          repo.countShortcut(s, pk), null));
    }
    all.addAll(parents);
    all.addAll(children);
    return all;
  }

  /** Section enfants masquée : le lien via(fromColumn) -> table est celui d'un raccourci de la table. */
  private static boolean replacedByShortcut(List<MetaShortcut> shortcuts, MetaLink l) {
    return shortcuts.stream().anyMatch(s -> l.fromTable().equals(s.via()) && l.toTable().equals(s.table())
        && l.fromColumns().equals(List.of(s.fromColumn())));
  }

  /**
   * Même objet présent plusieurs fois dans un sens, ou lien vers soi-même : le libellé précise la colonne du
   * lien, « Personne (Conjoint ou partenaire) ».
   */
  private static List<Relation> disambiguate(MetaModel model, List<Relation> relations, List<MetaLink> links) {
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
  public TablePage children(@PathVariable String table, @PathVariable String id,
      @PathVariable String linkId, @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    PortailContext ctx = source.current();
    MetaModel model = ctx.model();
    RowRepository repo = ctx.repo();
    TablePages pages = ctx.pages();
    MetaTable t = table(ctx, table);
    load(ctx, t, id);
    MetaShortcut shortcut = model.shortcuts().stream().filter(x -> x.id().equals(linkId)).findFirst().orElse(null);
    if (shortcut != null) {
      if (!shortcut.table().equals(t.name())) {
        throw new UnknownObjectException("Lien inconnu");
      }
      return pages.shortcutPage(shortcut, repo.shortcut(shortcut, decode(id), clampPage(page), clampSize(size)));
    }
    MetaLink l = model.links().stream().filter(x -> x.id().equals(linkId)).findFirst()
        .orElseThrow(() -> new UnknownObjectException("Lien inconnu"));
    MetaTable child = table(ctx, l.fromTable());
    return pages.page(child, repo.children(t.name(), decode(id), linkId, clampPage(page), clampSize(size)));
  }
}
