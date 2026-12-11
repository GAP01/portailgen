package fr.portailgen.core.io;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Remplacement atomique d'un fichier par un fichier temporaire. Sous Windows, un verrou passager (OneDrive, antivirus,
 * éditeur) fait échouer le déplacement ({@code AccessDeniedException} ou autre {@link FileSystemException}) : jusqu'à
 * 5 tentatives, espacées de 100, 200, 300 puis 400 ms. Fichier absent et déplacement atomique impossible ne sont pas
 * réessayés. Le dernier échec est rendu, les précédents lui sont attachés ({@code getSuppressed}).
 */
public final class AtomicFiles {

  static final long[] BACKOFF_MS = {100, 200, 300, 400};

  @FunctionalInterface
  interface Mover {
    void move(Path source, Path target) throws IOException;
  }

  @FunctionalInterface
  interface Sleeper {
    void sleep(long millis) throws InterruptedException;
  }

  static final Mover ATOMIC = (s, t) -> Files.move(s, t, StandardCopyOption.ATOMIC_MOVE,
      StandardCopyOption.REPLACE_EXISTING);

  private AtomicFiles() {
  }

  public static void replace(Path tmp, Path target) throws IOException {
    replace(tmp, target, ATOMIC, Thread::sleep);
  }

  static void replace(Path tmp, Path target, Mover mover, Sleeper sleeper) throws IOException {
    List<IOException> earlier = new ArrayList<>();
    for (int attempt = 0; ; attempt++) {
      try {
        mover.move(tmp, target);
        return;
      } catch (NoSuchFileException | AtomicMoveNotSupportedException e) {
        throw withEarlier(e, earlier);
      } catch (FileSystemException e) {
        if (attempt >= BACKOFF_MS.length) {
          throw withEarlier(e, earlier);
        }
        earlier.add(e);
        try {
          sleeper.sleep(BACKOFF_MS[attempt]);
        } catch (InterruptedException ie) {
          Thread.currentThread().interrupt();
          earlier.remove(earlier.size() - 1);
          throw withEarlier(e, earlier);
        }
      }
    }
  }

  private static IOException withEarlier(IOException last, List<IOException> earlier) {
    earlier.forEach(last::addSuppressed);
    return last;
  }
}
