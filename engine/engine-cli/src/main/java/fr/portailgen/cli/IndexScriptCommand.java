package fr.portailgen.cli;

import fr.portailgen.core.index.IndexScriptWriter;
import fr.portailgen.core.model.MetaModel;
import fr.portailgen.core.model.MetaModelJson;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** Écrit le script SQL des index recommandés ; ne l'exécute jamais. */
@Command(name = "index-script", mixinStandardHelpOptions = true,
    description = "Écrit un script SQL d'index recommandés à remettre au DBA (non exécuté)")
final class IndexScriptCommand implements Callable<Integer> {

  @Spec
  CommandSpec spec;

  @Option(names = "--metamodel", required = true, description = "Fichier metamodel.json")
  Path metamodel;

  @Option(names = "--out", required = true, description = "Fichier .sql à écrire")
  Path out;

  @Option(names = "--schema", description = "Schéma qualifiant les tables (facultatif)")
  String schema;

  @Override
  public Integer call() {
    MetaModel model;
    try {
      model = MetaModelJson.read(metamodel);
    } catch (RuntimeException e) {
      throw new InputException("Métamodèle illisible (" + metamodel + ") : " + e.getMessage());
    }
    try {
      Files.writeString(out, new IndexScriptWriter().write(model, schema), StandardCharsets.UTF_8);
    } catch (java.io.IOException | RuntimeException e) {
      throw new InputException("Impossible d'écrire le script (" + out + ") : " + e.getMessage());
    }
    PrintWriter stdout = spec.commandLine().getOut();
    stdout.println("Script d'index écrit : " + out + " (à remettre au DBA, non exécuté)");
    return 0;
  }
}
