package fr.portailgen.cli;

import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import picocli.CommandLine;
import picocli.CommandLine.Command;

/** Point d'entrée : {@code portail-cli analyse ...} et {@code portail-cli seed ...}. */
@Command(name = "portail-cli", mixinStandardHelpOptions = true,
    description = "Outils en ligne de commande du générateur de portail",
    subcommands = {AnalyseCommand.class, SeedCommand.class, IndexScriptCommand.class})
public final class PortailCli {

  public static void main(String[] args) {
    // Console interactive : flux par défaut du JVM (page de code de la console). Sortie redirigée : UTF-8.
    PrintStream out = System.console() == null
        ? new PrintStream(System.out, true, StandardCharsets.UTF_8) : System.out;
    PrintStream err = System.console() == null
        ? new PrintStream(System.err, true, StandardCharsets.UTF_8) : System.err;
    System.exit(execute(args, out, err));
  }

  /** Exécute la commande ; 0 succès, 2 erreur d'entrée, 1 erreur inattendue. */
  static int execute(String[] args, PrintStream out, PrintStream err) {
    PrintWriter o = new PrintWriter(out, true);
    PrintWriter e = new PrintWriter(err, true);
    CommandLine cl = new CommandLine(new PortailCli());
    cl.setOut(o);
    cl.setErr(e);
    cl.setExecutionExceptionHandler((ex, cmd, parseResult) -> {
      if (ex instanceof InputException) {
        e.println("Erreur : " + ex.getMessage());
        return 2;
      }
      e.println("Erreur inattendue : " + ex);
      return 1;
    });
    int code = cl.execute(args);
    o.flush();
    e.flush();
    return code;
  }
}
