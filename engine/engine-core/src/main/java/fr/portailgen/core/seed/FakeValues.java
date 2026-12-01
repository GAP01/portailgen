package fr.portailgen.core.seed;

import fr.portailgen.core.mcd.McdTypeRule;
import fr.portailgen.core.model.MetaColumn;
import fr.portailgen.core.model.MetaSeedHints;
import fr.portailgen.core.model.MetaSeedHints.ColumnFake;
import fr.portailgen.core.model.SqlType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Valeurs fictives guidées par les indications {@code fake} de {@code overrides.json} et valeurs plausibles
 * par défaut des modèles issus d'un MCD (dates 1990–aujourd'hui, décimaux positifs, indicateurs 0/1).
 */
final class FakeValues {

  static final List<String> NOMS = List.of("Martin", "Bernard", "Thomas", "Petit", "Robert", "Richard",
      "Durand", "Dubois", "Moreau", "Laurent", "Simon", "Michel", "Lefèvre", "Leroy", "Roux", "David",
      "Bertrand", "Morel", "Fournier", "Girard", "Bonnet", "Dupont", "Lambert", "Fontaine", "Rousseau",
      "Vincent", "Muller", "Lefebvre", "Faure", "André", "Mercier", "Blanc", "Guérin", "Boyer", "Garnier",
      "Chevalier", "François", "Legrand", "Gauthier", "Garcia", "Perrin", "Robin", "Clément", "Morin",
      "Nicolas", "Henry", "Roussel", "Mathieu", "Gautier", "Masson", "Marchand", "Duval", "Denis",
      "Dumont", "Marie", "Lemaire", "Noël", "Meyer", "Dufour", "Meunier", "Brun", "Blanchard", "Giraud",
      "Joly", "Rivière", "Lucas", "Brunet", "Gaillard", "Barbier", "Arnaud", "Martinez", "Gérard", "Roche",
      "Renard", "Schmitt", "Roy", "Leroux", "Colin", "Vidal", "Caron", "Picard", "Roger", "Fabre", "Aubert",
      "Lemoine", "Renaud", "Dumas", "Lacroix", "Olivier", "Philippe", "Bourgeois", "Pierre", "Benoît",
      "Rey", "Leclerc", "Payet", "Rolland", "Leclercq", "Guillaume", "Lecomte");

  static final List<String> PRENOMS = List.of("Jean", "Marie", "Pierre", "Michel", "Nathalie", "Isabelle",
      "Philippe", "Catherine", "Alain", "Sylvie", "Nicolas", "Christine", "François", "Françoise", "Patrick",
      "Monique", "Daniel", "Sophie", "Jacques", "Valérie", "Bernard", "Sandrine", "Christophe", "Céline",
      "Laurent", "Véronique", "Stéphane", "Nicole", "Éric", "Anne", "Frédéric", "Julie", "Thierry", "Chantal",
      "Olivier", "Martine", "David", "Aurélie", "Julien", "Brigitte", "Sébastien", "Hélène", "Pascal",
      "Émilie", "Thomas", "Camille", "Antoine", "Claire", "Louis", "Léa", "Paul", "Manon", "Hugo", "Chloé",
      "Lucas", "Emma", "Gabriel", "Jeanne", "Arthur", "Alice", "Henri", "Suzanne", "André", "Jacqueline",
      "René", "Simone", "Marcel", "Denise", "Georges", "Odette");

  static final List<String> VILLES = List.of("Paris", "Marseille", "Lyon", "Toulouse", "Nice", "Nantes",
      "Montpellier", "Strasbourg", "Bordeaux", "Lille", "Rennes", "Reims", "Toulon", "Saint-Étienne",
      "Le Havre", "Grenoble", "Dijon", "Angers", "Nîmes", "Villeurbanne", "Clermont-Ferrand", "Le Mans",
      "Aix-en-Provence", "Brest", "Tours", "Amiens", "Limoges", "Annecy", "Perpignan", "Metz", "Besançon",
      "Orléans", "Rouen", "Mulhouse", "Caen", "Nancy", "Poitiers", "Niort", "La Rochelle", "Pau", "Avignon",
      "Valence", "Chambéry", "Lorient", "Vannes", "Quimper", "Troyes", "Colmar", "Bayonne", "Ajaccio");

  private static final List<String> VOIES = List.of("rue", "avenue", "boulevard", "allée", "impasse",
      "chemin", "place");
  private static final List<String> NOMS_VOIES = List.of("de la République", "Victor Hugo", "Jean Jaurès",
      "de la Gare", "des Lilas", "du Moulin", "Pasteur", "de l'Église", "des Écoles", "du Général de Gaulle",
      "Gambetta", "de la Paix", "des Tilleuls", "du Château", "Voltaire", "Jules Ferry", "des Roses",
      "de Verdun", "du Stade", "Émile Zola");
  private static final String ALNUM = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

  static final LocalDate PLAUSIBLE_MIN = LocalDate.of(1990, 1, 1);
  private static final LocalDate BIRTH_MIN = LocalDate.of(1930, 1, 1);
  private static final LocalDate BIRTH_MAX = LocalDate.of(2000, 12, 31);
  private static final double PLAUSIBLE_DECIMAL_MAX = 100_000d;

  private final Random rnd;
  private final LocalDate today = LocalDate.now();

  FakeValues(Random rnd) {
    this.rnd = rnd;
  }

  /** Indication applicable à la colonne (connue et compatible avec son type), sinon ignorée. */
  static boolean applies(ColumnFake f, MetaColumn c) {
    return f != null && MetaSeedHints.FAKES.contains(f.fake())
        && MetaSeedHints.compatibleTypes(f.fake()).contains(c.type());
  }

  /** Valeur non nulle selon l'indication {@code f}, supposée applicable ({@link #applies}). */
  Object fake(MetaColumn c, ColumnFake f) {
    Object v = switch (f.fake()) {
      case "nom" -> pick(NOMS);
      case "prenom" -> pick(PRENOMS);
      case "ville" -> pick(VILLES);
      case "adresse" -> (1 + rnd.nextInt(150)) + " " + pick(VOIES) + " " + pick(NOMS_VOIES);
      case "codePostal" -> codePostal();
      case "telephone" -> String.format("0%d %02d %02d %02d %02d", 1 + rnd.nextInt(7), rnd.nextInt(100),
          rnd.nextInt(100), rnd.nextInt(100), rnd.nextInt(100));
      case "email" -> ascii(pick(PRENOMS)) + "." + ascii(pick(NOMS)) + "@exemple.fr";
      case "iban" -> "FR76" + digits(23);
      case "montant" -> c.type() == SqlType.INTEGER ? (Object) (1L + rnd.nextInt(100_000)) : montant();
      case "dateNaissance" -> at(c, between(BIRTH_MIN, BIRTH_MAX));
      case "datePassee", "dateFin" -> at(c, between(PLAUSIBLE_MIN, today));
      default -> code(c, f.values());
    };
    return v instanceof String s ? truncate(c, s) : v;
  }

  /**
   * Valeur plausible sans indication (modèles issus d'un MCD) : date 1990–aujourd'hui, décimal positif à
   * 2 décimales, indicateur 0/1 pour un entier de lettre {@code E}, code court pour un texte de lettre
   * {@code C} ; {@code null} si aucune règle.
   */
  Object plausible(MetaColumn c) {
    return switch (c.type()) {
      case DATE, TIMESTAMP -> at(c, between(PLAUSIBLE_MIN, today));
      case DECIMAL -> {
        int scale = c.scale() != null && c.scale() >= 0 ? Math.min(c.scale(), 2) : 2;
        int intDigits = c.precision() != null && c.precision() > 0 ? Math.max(c.precision() - scale, 0) : 6;
        double bound = Math.min(Math.pow(10, intDigits), PLAUSIBLE_DECIMAL_MAX);
        yield BigDecimal.valueOf(rnd.nextDouble() * bound).setScale(scale, RoundingMode.DOWN);
      }
      case INTEGER -> "E".equals(McdTypeRule.typeLetter(c.name())) ? (Object) (long) rnd.nextInt(2) : null;
      case STRING -> "C".equals(McdTypeRule.typeLetter(c.name())) ? truncate(c, (String) code(c, List.of())) : null;
      default -> null;
    };
  }

  /**
   * Date de fin : dans la seconde moitié de l'intervalle {@code ]from, aujourd'hui]} (pas de décès au berceau ni de
   * rôle clos le lendemain) ; aujourd'hui si {@code from} n'est pas passé.
   */
  Object after(MetaColumn c, LocalDate from) {
    if (!from.isBefore(today)) {
      return at(c, today);
    }
    long half = ChronoUnit.DAYS.between(from, today) / 2;
    return at(c, between(from.plusDays(Math.max(half, 1)), today));
  }

  private String pick(List<String> values) {
    return values.get(rnd.nextInt(values.size()));
  }

  private String codePostal() {
    int dept = 1 + rnd.nextInt(95);
    if (dept == 20) {
      dept = 21;
    }
    return String.format("%02d%03d", dept, rnd.nextInt(100) * 10);
  }

  private String digits(int n) {
    StringBuilder sb = new StringBuilder(n);
    for (int i = 0; i < n; i++) {
      sb.append((char) ('0' + rnd.nextInt(10)));
    }
    return sb.toString();
  }

  private BigDecimal montant() {
    return BigDecimal.valueOf(1 + rnd.nextInt(5_000_000), 2);
  }

  private Object code(MetaColumn c, List<String> values) {
    if (c.type() == SqlType.INTEGER) {
      if (!values.isEmpty()) {
        String v = pick(values);
        try {
          return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
          // valeur non numérique : code entier quelconque
        }
      }
      return 1L + rnd.nextInt(999);
    }
    if (!values.isEmpty()) {
      return pick(values);
    }
    int n = 3 + rnd.nextInt(2);
    StringBuilder sb = new StringBuilder(n);
    for (int i = 0; i < n; i++) {
      sb.append(ALNUM.charAt(rnd.nextInt(ALNUM.length())));
    }
    return sb.toString();
  }

  private LocalDate between(LocalDate min, LocalDate max) {
    return min.plusDays(rnd.nextInt((int) ChronoUnit.DAYS.between(min, max) + 1));
  }

  private Object at(MetaColumn c, LocalDate d) {
    return c.type() == SqlType.TIMESTAMP ? LocalDateTime.of(d, LocalTime.ofSecondOfDay(rnd.nextInt(86_400))) : d;
  }

  /** Minuscules, sans accents ni espaces ni apostrophes (adresse électronique). */
  static String ascii(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT).replaceAll("[^a-z-]", "");
  }

  private static String truncate(MetaColumn c, String s) {
    if (c.type() != SqlType.STRING || c.length() == null || c.length() <= 0 || s.length() <= c.length()) {
      return s;
    }
    return s.substring(0, c.length());
  }
}
