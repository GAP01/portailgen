package fr.portailgen.cli;

import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaModelJson;
import fr.portailgen.core.seed.DemoSchemaWriter;
import fr.portailgen.core.seed.FakeDataGenerator;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.Callable;
import org.postgresql.ds.PGSimpleDataSource;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** Recrée le schéma de démonstration dans PostgreSQL et le remplit de données fictives. */
@Command(name = "seed", mixinStandardHelpOptions = true,
    description = "Crée la base de démonstration et la remplit de données fictives")
final class SeedCommand implements Callable<Integer> {

  @Spec
  CommandSpec spec;

  @Option(names = "--metamodel", required = true, description = "Fichier metamodel.json")
  Path metamodel;

  @Option(names = "--jdbc-url", required = true, description = "URL JDBC PostgreSQL de démonstration")
  String url;

  @Option(names = "--user", required = true, description = "Utilisateur")
  String user;

  @Option(names = "--password", required = true, description = "Mot de passe")
  String password;

  @Option(names = "--rows", defaultValue = "1000",
      description = "Lignes dans la table centrale (défaut : ${DEFAULT-VALUE})")
  int rows;

  @Option(names = "--force",
      description = "Écrase les tables existantes même si la base n'a pas été créée par seed (DESTRUCTIF)")
  boolean force;

  @Option(names = "--seed", defaultValue = "42", description = "Graine aléatoire (défaut : ${DEFAULT-VALUE})")
  long seed;

  @Override
  public Integer call() {
    PrintWriter stdout = spec.commandLine().getOut();
    if (!Files.isReadable(metamodel)) {
      throw new InputException("Métamodèle introuvable ou illisible : " + metamodel);
    }
    MetaModel model;
    try {
      model = MetaModelJson.read(metamodel);
    } catch (RuntimeException e) {
      throw new InputException("Métamodèle invalide (" + metamodel + ") : " + e.getMessage());
    }
    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl(url);
    ds.setUser(user);
    ds.setPassword(password);
    ds.setLoginTimeout(10);
    try (Connection c = ds.getConnection()) {
      if (!c.isValid(5)) {
        throw new InputException("Connexion invalide (" + url + ")");
      }
    } catch (SQLException e) {
      throw new InputException("Connexion impossible (" + url + ") : " + e.getMessage());
    }
    List<String> warnings;
    try {
      warnings = new DemoSchemaWriter().recreate(ds, model, force);
    } catch (DemoSchemaWriter.NotADemoDatabaseException e) {
      throw new InputException(e.getMessage());
    }
    new FakeDataGenerator().fill(ds, model, rows, seed);
    for (String w : warnings) {
      stdout.println("Avertissement : " + w);
    }
    stdout.println("Base de démonstration remplie : " + rows + " lignes dans " + model.centralTable()
        + " (graine " + seed + ")");
    return 0;
  }
}
