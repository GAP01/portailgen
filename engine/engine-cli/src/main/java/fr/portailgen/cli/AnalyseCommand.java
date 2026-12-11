package fr.portailgen.cli;

import fr.portailgen.core.ddl.OracleDdlReader;
import fr.portailgen.core.detect.AnalysisReport;
import fr.portailgen.core.detect.Detector;
import fr.portailgen.core.introspect.PostgresIntrospector;
import fr.portailgen.core.mcd.McdReader;
import fr.portailgen.core.model.MetaModelJson;
import fr.portailgen.core.overrides.Overrides;
import fr.portailgen.core.overrides.OverridesMerger;
import fr.portailgen.core.raw.RawSchema;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import org.postgresql.ds.PGSimpleDataSource;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** Analyse un DDL Oracle, un MCD NatStar ou un schéma PostgreSQL et écrit le métamodèle. */
@Command(name = "analyse", mixinStandardHelpOptions = true,
    description = "Analyse un schéma et écrit le métamodèle JSON")
final class AnalyseCommand implements Callable<Integer> {

  static final class Source {
    @Option(names = "--ddl", description = "Fichier .sql ou répertoire de scripts DDL Oracle")
    Path ddl;

    @Option(names = "--mcd", description = "Modèle NatStar exporté en JSON (MCD)")
    Path mcd;

    @ArgGroup(exclusive = false)
    Jdbc jdbc;
  }

  static final class Jdbc {
    @Option(names = "--jdbc-url", required = true, description = "URL JDBC PostgreSQL")
    String url;
    @Option(names = "--user", required = true, description = "Utilisateur")
    String user;
    @Option(names = "--password", required = true, description = "Mot de passe")
    String password;
    @Option(names = "--schema", required = true, description = "Schéma à introspecter")
    String schema;
  }

  @Spec
  CommandSpec spec;

  @ArgGroup(multiplicity = "1")
  Source source;

  @Option(names = "--overrides", description = "Fichier overrides.json (corrections manuelles)")
  Path overrides;

  @Option(names = "--out", required = true, description = "Fichier metamodel.json à écrire")
  Path out;

  @Override
  public Integer call() {
    PrintWriter stdout = spec.commandLine().getOut();
    RawSchema raw;
    String label;
    if (source.ddl != null) {
      if (!Files.exists(source.ddl)) {
        throw new InputException("DDL introuvable : " + source.ddl);
      }
      try {
        raw = new OracleDdlReader().read(source.ddl);
      } catch (RuntimeException e) {
        throw new InputException("DDL illisible (" + source.ddl + ") : " + e.getMessage());
      }
      label = source.ddl.toString();
    } else if (source.mcd != null) {
      if (!Files.exists(source.mcd)) {
        throw new InputException("MCD introuvable : " + source.mcd);
      }
      try {
        raw = McdReader.read(source.mcd);
      } catch (RuntimeException e) {
        throw new InputException("MCD illisible (" + source.mcd + ") : " + e.getMessage());
      }
      label = "mcd:" + source.mcd.getFileName();
    } else {
      Jdbc j = source.jdbc;
      PGSimpleDataSource ds = new PGSimpleDataSource();
      ds.setUrl(j.url);
      ds.setUser(j.user);
      ds.setPassword(j.password);
      ds.setLoginTimeout(10);
      try {
        raw = new PostgresIntrospector().read(ds, j.schema);
      } catch (RuntimeException e) {
        throw new InputException("Connexion ou introspection impossible (" + j.url + ") : " + e.getMessage());
      }
      if (raw.tables().isEmpty()) {
        throw new InputException("Aucune table trouvée dans le schéma " + j.schema
            + " (attention à la casse : PostgreSQL distingue public de PUBLIC)");
      }
      label = j.url + "#" + j.schema;
    }

    Overrides ov;
    if (overrides == null) {
      ov = Overrides.empty();
    } else {
      try {
        ov = Overrides.read(overrides);
      } catch (RuntimeException e) {
        throw new InputException("Fichier d'overrides invalide (" + overrides + ") : " + e.getMessage());
      }
    }

    AnalysisReport report = new OverridesMerger().merge(new Detector().detect(raw, label), ov);
    try {
      MetaModelJson.write(report.model(), out);
    } catch (RuntimeException e) {
      throw new InputException("Impossible d'écrire le métamodèle (" + out + ") : " + e.getMessage());
    }
    stdout.println("Métamodèle écrit : " + out + " (" + report.model().tables().size() + " tables, "
        + report.model().links().size() + " liens, table centrale : " + report.model().centralTable() + ")");
    for (String w : report.warnings()) {
      stdout.println("Avertissement : " + w);
    }
    return 0;
  }
}
