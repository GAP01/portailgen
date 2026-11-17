package fr.portailgen.core.seed;

import fr.portailgen.core.model.LinkSource;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaLink;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaTable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import javax.sql.DataSource;
import net.datafaker.Faker;

/**
 * Remplit la base de démonstration avec des données fictives plausibles et déterministes (même
 * {@code seed} et même modèle donnent les mêmes données).
 */
public final class FakeDataGenerator {

  private static final int BATCH_SIZE = 1000;
  private static final int MAX_CHILDREN = 5;
  private static final double ORPHAN_RATE = 0.02;
  private static final double NULL_LINK_RATE = 0.15;
  private static final double NULL_VALUE_RATE = 0.10;
  private static final double DEATH_RATE = 0.40;
  private static final double CYCLE_UPDATE_RATE = 0.30;
  private static final LocalDate BIRTH_MIN = LocalDate.of(1920, 1, 1);
  private static final LocalDate BIRTH_MAX = LocalDate.of(1990, 12, 31);
  private static final LocalDate DEATH_CAP = LocalDate.of(2025, 12, 31);

  /** Ordre de remplissage (parents d'abord) et liens dont la colonne est remplie en second temps. */
  record Plan(List<MetaTable> order, Set<MetaLink> deferred) {
  }

  /** Lignes générées d'une table, conservées en mémoire pour référencer les enfants. */
  private static final class Rows {
    final MetaTable table;
    final Map<String, Integer> index = new HashMap<>();
    final List<Object[]> data = new ArrayList<>();
    final Set<List<Object>> pks = new HashSet<>();

    Rows(MetaTable table) {
      this.table = table;
      for (int i = 0; i < table.columns().size(); i++) {
        index.put(table.columns().get(i).name(), i);
      }
    }
  }

  private Random rnd;
  private Faker faker;
  private MetaModel model;
  private Plan plan;
  private int centralRows;
  private final Map<String, Rows> rowsByTable = new HashMap<>();

  public void fill(DataSource ds, MetaModel model, int centralRows, long seed) {
    Plan plan = plan(model); // échoue avant tout accès à la base
    this.model = model;
    this.plan = plan;
    this.centralRows = centralRows;
    this.rnd = new Random(seed);
    this.faker = new Faker(Locale.FRENCH, rnd);
    rowsByTable.clear();
    try (Connection c = ds.getConnection()) {
      c.setAutoCommit(false);
      try {
        for (MetaTable t : plan.order()) {
          Rows rows = new Rows(t);
          rowsByTable.put(t.name(), rows);
          generate(rows);
          insert(c, rows);
        }
        for (MetaLink l : plan.deferred()) {
          updateDeferred(c, l);
        }
        c.commit();
      } catch (SQLException | RuntimeException e) {
        c.rollback();
        throw e;
      }
    } catch (SQLException e) {
      throw new IllegalStateException("Remplissage de la base de démonstration impossible : " + e.getMessage(), e);
    } finally {
      rowsByTable.clear();
    }
  }

  // ---------------------------------------------------------------- planification

  static Plan plan(MetaModel m) {
    List<MetaLink> links = m.links().stream()
        .filter(l -> m.table(l.fromTable()).isPresent() && m.table(l.toTable()).isPresent()).toList();
    Set<MetaLink> deferred = new LinkedHashSet<>();
    for (MetaLink l : links) {
      if (l.fromTable().equals(l.toTable())) {
        if (!breakable(m, l)) {
          throw new IllegalStateException("Auto-lien " + l.id() + " impossible à remplir : colonne non nullable (table "
              + l.fromTable() + ")");
        }
        deferred.add(l);
      }
    }
    List<MetaTable> remaining = new ArrayList<>(m.tables());
    List<MetaTable> order = new ArrayList<>();
    while (!remaining.isEmpty()) {
      Set<String> names = new HashSet<>();
      remaining.forEach(t -> names.add(t.name()));
      MetaTable ready = null;
      for (MetaTable t : remaining) {
        boolean ok = true;
        for (MetaLink l : links) {
          if (l.fromTable().equals(t.name()) && !deferred.contains(l) && !l.toTable().equals(t.name())
              && names.contains(l.toTable())) {
            ok = false;
            break;
          }
        }
        if (ok) {
          ready = t;
          break;
        }
      }
      if (ready != null) {
        order.add(ready);
        remaining.remove(ready);
        continue;
      }
      // Cycle : on ne garde que les tables réellement prises dans un cycle, puis on rompt un lien nullable.
      Set<String> cyclic = new HashSet<>(names);
      boolean changed = true;
      while (changed) {
        changed = false;
        for (String n : new ArrayList<>(cyclic)) {
          boolean referenced = false;
          for (MetaLink l : links) {
            if (l.toTable().equals(n) && !l.fromTable().equals(n) && cyclic.contains(l.fromTable())
                && !deferred.contains(l)) {
              referenced = true;
              break;
            }
          }
          if (!referenced) {
            cyclic.remove(n);
            changed = true;
          }
        }
      }
      MetaLink toBreak = null;
      for (MetaLink l : links) {
        if (!deferred.contains(l) && cyclic.contains(l.fromTable()) && cyclic.contains(l.toTable())
            && breakable(m, l)) {
          toBreak = l;
          break;
        }
      }
      if (toBreak == null) {
        List<String> inCycle = m.tables().stream().map(MetaTable::name).filter(cyclic::contains).toList();
        throw new IllegalStateException("Cycle de liens impossible à rompre (aucune colonne de lien nullable) entre les tables : "
            + String.join(", ", inCycle));
      }
      deferred.add(toBreak);
    }
    return new Plan(order, deferred);
  }

  private static boolean breakable(MetaModel m, MetaLink l) {
    MetaTable t = m.table(l.fromTable()).orElseThrow();
    for (String col : l.fromColumns()) {
      MetaColumn c = t.columns().stream().filter(x -> x.name().equals(col)).findFirst().orElse(null);
      if (c == null || !c.nullable() || t.primaryKey().contains(col)) {
        return false;
      }
    }
    return true;
  }

  // ---------------------------------------------------------------- génération

  private List<MetaLink> outgoing(MetaTable t) {
    return model.links().stream()
        .filter(l -> l.fromTable().equals(t.name()) && !plan.deferred().contains(l)
            && model.table(l.toTable()).isPresent())
        .toList();
  }

  private void generate(Rows rows) {
    MetaTable t = rows.table;
    List<MetaLink> outs = outgoing(t);
    MetaLink main = null;
    if (!t.name().equals(model.centralTable())) {
      for (MetaLink l : outs) {
        if (!allNullable(t, l)) {
          main = l;
          break;
        }
      }
      if (main == null && !outs.isEmpty()) {
        main = outs.get(0);
      }
    }
    if (main == null) {
      for (int i = 1; i <= centralRows; i++) {
        addRow(rows, outs, null, null, i);
      }
    } else {
      Rows parents = rowsByTable.get(main.toTable());
      for (Object[] parent : parents.data) {
        int k = rnd.nextInt(MAX_CHILDREN + 1);
        for (int i = 1; i <= k; i++) {
          addRow(rows, outs, main, parent, i);
        }
      }
    }
  }

  private static boolean allNullable(MetaTable t, MetaLink l) {
    return l.fromColumns().stream().allMatch(n -> {
      MetaColumn c = column(t, n);
      return c != null && c.nullable();
    });
  }

  private static MetaColumn column(MetaTable t, String name) {
    for (MetaColumn c : t.columns()) {
      if (c.name().equals(name)) {
        return c;
      }
    }
    return null;
  }

  private void addRow(Rows rows, List<MetaLink> outs, MetaLink main, Object[] mainParent, int ordinal) {
    MetaTable t = rows.table;
    int n = t.columns().size();
    Object[] v = new Object[n];
    boolean[] set = new boolean[n];

    for (MetaLink l : model.links()) {
      if (l.fromTable().equals(t.name()) && plan.deferred().contains(l)) {
        for (String c : l.fromColumns()) {
          set[rows.index.get(c)] = true; // NULL, rempli ensuite par UPDATE
        }
      }
    }
    for (MetaLink l : outs) {
      Rows parents = rowsByTable.get(l.toTable());
      Object[] parent;
      if (l == main) {
        parent = mainParent;
      } else {
        boolean nullable = linkNullable(t, l);
        if (nullable && rnd.nextDouble() < NULL_LINK_RATE) {
          markNull(rows, l, set);
          continue;
        }
        if (parents.data.isEmpty()) {
          if (nullable) {
            markNull(rows, l, set);
            continue;
          }
          if (l.source() == LinkSource.DECLARED_FK) {
            return; // pas de parent possible : ligne ignorée
          }
          parent = null;
        } else {
          parent = parents.data.get(rnd.nextInt(parents.data.size()));
        }
      }
      boolean orphan = l.source() != LinkSource.DECLARED_FK && rnd.nextDouble() < ORPHAN_RATE;
      for (int i = 0; i < l.fromColumns().size(); i++) {
        int idx = rows.index.get(l.fromColumns().get(i));
        if (set[idx]) {
          continue;
        }
        MetaColumn fromCol = t.columns().get(idx);
        Object value = parent == null ? null : parent[parents.index.get(l.toColumns().get(i))];
        if ((orphan && i == 0) || parent == null) {
          Object o = orphanValue(fromCol);
          if (o != null) {
            value = o;
          }
        }
        v[idx] = value;
        set[idx] = true;
      }
    }

    Set<String> pk = new HashSet<>(t.primaryKey());
    boolean singlePk = t.primaryKey().size() == 1;
    for (int i = 0; i < n; i++) {
      if (set[i] || isToken(t.columns().get(i), "DECES")) {
        continue;
      }
      MetaColumn c = t.columns().get(i);
      if (pk.contains(c.name())) {
        v[i] = pkValue(c, singlePk ? rows.data.size() + 1L : ordinal);
      } else if (c.nullable() && rnd.nextDouble() < NULL_VALUE_RATE) {
        v[i] = null;
      } else {
        v[i] = value(c);
      }
    }
    for (int i = 0; i < n; i++) { // deuxième passe : dates de décès, postérieures à la naissance
      MetaColumn c = t.columns().get(i);
      if (set[i] || !isToken(c, "DECES")) {
        continue;
      }
      v[i] = deathValue(t, c, v);
    }

    if (!t.primaryKey().isEmpty()) {
      List<Object> key = new ArrayList<>();
      for (String p : t.primaryKey()) {
        key.add(v[rows.index.get(p)]);
      }
      if (!rows.pks.add(key)) {
        return; // doublon de clé : ligne ignorée
      }
    }
    rows.data.add(v);
  }

  private static boolean linkNullable(MetaTable t, MetaLink l) {
    return l.fromColumns().stream().allMatch(c -> {
      MetaColumn col = column(t, c);
      return col != null && col.nullable() && !t.primaryKey().contains(c);
    });
  }

  private static void markNull(Rows rows, MetaLink l, boolean[] set) {
    for (String c : l.fromColumns()) {
      set[rows.index.get(c)] = true;
    }
  }

  private Object pkValue(MetaColumn c, long n) {
    return switch (c.type()) {
      case INTEGER -> n;
      case STRING -> {
        int w = width(c);
        String s = String.format("%0" + w + "d", n);
        yield s.length() > w ? s.substring(s.length() - w) : s;
      }
      default -> value(c);
    };
  }

  private static int width(MetaColumn c) {
    return Math.min(c.length() != null && c.length() > 0 ? c.length() : 10, 10);
  }

  /** Valeur d'identifiant inexistante (les vraies clés générées sont petites et suivies). */
  private Object orphanValue(MetaColumn from) {
    switch (from.type()) {
      case INTEGER:
        return 900_000_000L + rnd.nextInt(1_000_000);
      case STRING:
        int w = width(from);
        if (w < 2) {
          return "9";
        }
        return "9" + String.format("%0" + (w - 1) + "d", rnd.nextInt((int) Math.pow(10, w - 1)));
      default:
        return null;
    }
  }

  private static boolean isToken(MetaColumn c, String token) {
    return Arrays.asList(c.name().toUpperCase(Locale.ROOT).split("_")).contains(token);
  }

  private static boolean anyToken(MetaColumn c, String... tokens) {
    for (String t : tokens) {
      if (isToken(c, t)) {
        return true;
      }
    }
    return false;
  }

  private Object value(MetaColumn c) {
    switch (c.type()) {
      case STRING:
      case TEXT:
      case OTHER:
        return text(c);
      case INTEGER: {
        long max = c.precision() != null && c.precision() > 0 && c.precision() < 18
            ? (long) Math.pow(10, c.precision()) - 1 : Long.MAX_VALUE;
        long cap = anyToken(c, "MT", "MONTANT") ? 500_000L : 9_999L;
        return (long) rnd.nextInt((int) Math.min(Math.min(max, cap), Integer.MAX_VALUE - 1) + 1);
      }
      case DECIMAL:
        return decimal(c);
      case DATE:
        if (isToken(c, "NAISS")) {
          return BIRTH_MIN.plusDays(rnd.nextInt((int) ChronoUnit.DAYS.between(BIRTH_MIN, BIRTH_MAX) + 1));
        }
        return LocalDate.of(2000, 1, 1).plusDays(rnd.nextInt(9_000));
      case TIMESTAMP:
        LocalDate d = isToken(c, "NAISS")
            ? BIRTH_MIN.plusDays(rnd.nextInt((int) ChronoUnit.DAYS.between(BIRTH_MIN, BIRTH_MAX) + 1))
            : LocalDate.of(2000, 1, 1).plusDays(rnd.nextInt(9_000));
        return LocalDateTime.of(d, LocalTime.ofSecondOfDay(rnd.nextInt(86_400)));
      case BOOLEAN:
        return rnd.nextBoolean();
      default:
        return null;
    }
  }

  private String text(MetaColumn c) {
    String s;
    if (isToken(c, "PRENOM")) {
      s = faker.name().firstName();
    } else if (isToken(c, "NOM")) {
      s = faker.name().lastName();
    } else if (isToken(c, "CP")) {
      s = faker.address().zipCode();
    } else if (isToken(c, "VILLE")) {
      s = faker.address().city();
    } else if (anyToken(c, "ADR", "LIGNE")) {
      s = faker.address().streetAddress();
    } else if (c.type() == fr.portailgen.core.model.SqlType.TEXT) {
      s = faker.lorem().paragraph();
    } else if (c.length() == null || c.length() >= 20) {
      s = faker.lorem().sentence();
    } else {
      s = faker.lorem().word();
    }
    int max = c.type() == fr.portailgen.core.model.SqlType.STRING
        ? (c.length() != null && c.length() > 0 ? c.length() : 255) : Integer.MAX_VALUE;
    return s.length() > max ? s.substring(0, max) : s;
  }

  private BigDecimal decimal(MetaColumn c) {
    int scale = c.scale() != null && c.scale() >= 0 ? c.scale() : 2;
    int intDigits = c.precision() != null && c.precision() > 0 ? Math.max(c.precision() - scale, 0) : 6;
    double bound = Math.pow(10, intDigits);
    if (anyToken(c, "MT", "MONTANT")) {
      bound = Math.min(bound, 500_000d);
    }
    return BigDecimal.valueOf(rnd.nextDouble() * bound).setScale(scale, RoundingMode.DOWN);
  }

  private Object deathValue(MetaTable t, MetaColumn c, Object[] v) {
    if (c.nullable() && rnd.nextDouble() >= DEATH_RATE) {
      return null;
    }
    LocalDate birth = null;
    for (int i = 0; i < t.columns().size(); i++) {
      if (isToken(t.columns().get(i), "NAISS")) {
        Object b = v[i];
        if (b instanceof LocalDate d) {
          birth = d;
        } else if (b instanceof LocalDateTime dt) {
          birth = dt.toLocalDate();
        }
        if (birth != null) {
          break;
        }
      }
    }
    if (birth == null) {
      birth = BIRTH_MIN.plusDays(rnd.nextInt((int) ChronoUnit.DAYS.between(BIRTH_MIN, BIRTH_MAX) + 1));
    }
    long room = Math.max(1, Math.min(ChronoUnit.DAYS.between(birth, DEATH_CAP), 95L * 365));
    LocalDate death = birth.plusDays(1 + rnd.nextInt((int) room));
    if (c.type() == fr.portailgen.core.model.SqlType.TIMESTAMP) {
      return LocalDateTime.of(death, LocalTime.ofSecondOfDay(rnd.nextInt(86_400)));
    }
    return death;
  }

  // ---------------------------------------------------------------- JDBC

  private void insert(Connection c, Rows rows) throws SQLException {
    MetaTable t = rows.table;
    if (rows.data.isEmpty()) {
      return;
    }
    String sql = "INSERT INTO " + DemoSchemaWriter.q(t.name()) + " ("
        + DemoSchemaWriter.cols(t.columns().stream().map(MetaColumn::name).toList()) + ") VALUES ("
        + String.join(", ", java.util.Collections.nCopies(t.columns().size(), "?")) + ")";
    try (PreparedStatement ps = c.prepareStatement(sql)) {
      int pending = 0;
      for (Object[] row : rows.data) {
        for (int i = 0; i < row.length; i++) {
          bind(ps, i + 1, t.columns().get(i), row[i]);
        }
        ps.addBatch();
        if (++pending == BATCH_SIZE) {
          ps.executeBatch();
          pending = 0;
        }
      }
      if (pending > 0) {
        ps.executeBatch();
      }
    }
  }

  private static void bind(PreparedStatement ps, int pos, MetaColumn c, Object v) throws SQLException {
    if (v == null) {
      ps.setObject(pos, null);
      return;
    }
    switch (c.type()) {
      case INTEGER -> ps.setLong(pos, v instanceof Number n ? n.longValue() : Long.parseLong(v.toString()));
      case DECIMAL -> ps.setBigDecimal(pos, v instanceof BigDecimal b ? b : new BigDecimal(v.toString()));
      case BOOLEAN -> ps.setBoolean(pos, v instanceof Boolean b ? b : Boolean.parseBoolean(v.toString()));
      case DATE, TIMESTAMP -> ps.setObject(pos, v);
      default -> ps.setString(pos, v.toString());
    }
  }

  /** Fait pointer environ 30 % des lignes vers une autre ligne existante (liens de cycle). */
  private void updateDeferred(Connection c, MetaLink l) throws SQLException {
    Rows from = rowsByTable.get(l.fromTable());
    Rows to = rowsByTable.get(l.toTable());
    MetaTable t = from.table;
    if (t.primaryKey().isEmpty() || from.data.isEmpty() || to.data.isEmpty()) {
      return;
    }
    boolean self = from == to;
    String sql = "UPDATE " + DemoSchemaWriter.q(t.name()) + " SET "
        + String.join(", ", l.fromColumns().stream().map(x -> DemoSchemaWriter.q(x) + " = ?").toList())
        + " WHERE " + String.join(" AND ", t.primaryKey().stream().map(x -> DemoSchemaWriter.q(x) + " = ?").toList());
    try (PreparedStatement ps = c.prepareStatement(sql)) {
      int pending = 0;
      for (int i = 0; i < from.data.size(); i++) {
        if (rnd.nextDouble() >= CYCLE_UPDATE_RATE) {
          continue;
        }
        int j;
        if (self) {
          if (to.data.size() < 2) {
            continue;
          }
          j = rnd.nextInt(to.data.size() - 1);
          if (j >= i) {
            j++;
          }
        } else {
          j = rnd.nextInt(to.data.size());
        }
        int pos = 1;
        for (int k = 0; k < l.fromColumns().size(); k++) {
          MetaColumn fc = column(t, l.fromColumns().get(k));
          bind(ps, pos++, fc, to.data.get(j)[to.index.get(l.toColumns().get(k))]);
        }
        for (String p : t.primaryKey()) {
          bind(ps, pos++, column(t, p), from.data.get(i)[from.index.get(p)]);
        }
        ps.addBatch();
        if (++pending == BATCH_SIZE) {
          ps.executeBatch();
          pending = 0;
        }
      }
      if (pending > 0) {
        ps.executeBatch();
      }
    }
  }
}
