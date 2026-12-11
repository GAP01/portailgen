package fr.portailgen.atelier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class SeedJobTest {

  private static SeedJob.Status await(SeedJob job) throws InterruptedException {
    for (int i = 0; i < 200 && job.status().state() == SeedJob.State.RUNNING; i++) {
      Thread.sleep(25);
    }
    return job.status();
  }

  @Test
  void erreurFatalePasseEnEchecEtLibereLaFile() throws Exception {
    try (SeedJob job = new SeedJob()) {
      job.launch(() -> {
        throw new NoClassDefFoundError();
      });
      SeedJob.Status s = await(job);
      assertThat(s.state()).isEqualTo(SeedJob.State.FAILED);
      assertThat(s.message()).isEqualTo("Génération impossible : NoClassDefFoundError");

      job.launch(() -> new SeedJob.Status(SeedJob.State.DONE, "ok", List.of()));
      assertThat(await(job).state()).isEqualTo(SeedJob.State.DONE);
    }
  }

  @Test
  void secondeGenerationPendantQueLaPremiereTourneRefusee() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    try (SeedJob job = new SeedJob()) {
      job.launch(() -> {
        try {
          release.await();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        return new SeedJob.Status(SeedJob.State.DONE, "ok", List.of());
      });
      assertThatThrownBy(() -> job.launch(() -> null)).isInstanceOf(AtelierService.Refus.class);
      release.countDown();
      assertThat(await(job).state()).isEqualTo(SeedJob.State.DONE);
    }
  }

  @Test
  void soumissionApresArretNeResteJamaisEnCours() {
    SeedJob job = new SeedJob();
    job.close();
    assertThatThrownBy(() -> job.launch(() -> null)).isInstanceOf(AtelierService.Refus.class);
    assertThat(job.status().state()).isEqualTo(SeedJob.State.FAILED);
  }
}
