package fr.portailgen.core.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicFilesTest {

  @TempDir
  Path dir;

  private final List<Long> sleeps = new ArrayList<>();

  private AtomicFiles.Mover failing(int failures, java.util.function.Supplier<java.io.IOException> error) {
    int[] calls = {0};
    return (src, dst) -> {
      if (calls[0]++ < failures) {
        throw error.get();
      }
      AtomicFiles.ATOMIC.move(src, dst);
    };
  }

  @Test
  void remplaceLeFichier() throws Exception {
    Path tmp = Files.writeString(dir.resolve("f.tmp"), "nouveau");
    Path target = Files.writeString(dir.resolve("f"), "ancien");
    AtomicFiles.replace(tmp, target);
    assertThat(target).hasContent("nouveau");
    assertThat(tmp).doesNotExist();
  }

  @Test
  void verrouPassagerReessayeAvecAttenteCroissante() throws Exception {
    Path tmp = Files.writeString(dir.resolve("f.tmp"), "nouveau");
    Path target = dir.resolve("f");
    AtomicFiles.replace(tmp, target, failing(3, () -> new FileSystemException("f", null, "verrouillé")),
        sleeps::add);
    assertThat(target).hasContent("nouveau");
    assertThat(sleeps).containsExactly(100L, 200L, 300L);
  }

  @Test
  void cinqEchecsRenvoientLeDernierAvecLesPrecedentsSupprimes() throws Exception {
    Path tmp = Files.writeString(dir.resolve("f.tmp"), "nouveau");
    assertThatThrownBy(() -> AtomicFiles.replace(tmp, dir.resolve("f"),
        failing(99, () -> new AccessDeniedException("f")), sleeps::add))
        .isInstanceOf(AccessDeniedException.class)
        .satisfies(e -> assertThat(e.getSuppressed()).hasSize(4));
    assertThat(sleeps).containsExactly(100L, 200L, 300L, 400L);
  }

  @Test
  void fichierAbsentOuDeplacementAtomiqueImpossiblePasDeNouvelEssai() throws Exception {
    Path tmp = Files.writeString(dir.resolve("f.tmp"), "nouveau");
    assertThatThrownBy(() -> AtomicFiles.replace(tmp, dir.resolve("f"),
        failing(99, () -> new NoSuchFileException("f")), sleeps::add)).isInstanceOf(NoSuchFileException.class);
    assertThatThrownBy(() -> AtomicFiles.replace(tmp, dir.resolve("f"),
        failing(99, () -> new AtomicMoveNotSupportedException("a", "b", "non")), sleeps::add))
        .isInstanceOf(AtomicMoveNotSupportedException.class);
    assertThat(sleeps).isEmpty();
  }
}
