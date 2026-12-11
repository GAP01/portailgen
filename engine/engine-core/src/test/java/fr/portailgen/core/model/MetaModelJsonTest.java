package fr.portailgen.core.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MetaModelJsonTest {

  @Test
  void roundTrip(@TempDir Path dir) {
    var model = new MetaModel("test", List.of(new MetaTable("PERSONNE", "Personne",
        List.of(new MetaColumn("ID_PERSONNE", "Id personne", SqlType.INTEGER, "NUMBER", null, 10, 0, false, false)),
        List.of("ID_PERSONNE"), List.of())), List.of(), "PERSONNE");
    MetaModelJson.write(model, dir.resolve("m.json"));
    assertThat(MetaModelJson.read(dir.resolve("m.json"))).isEqualTo(model);
  }

  @Test
  void roundTripListSearchColumnsAndBadge(@TempDir Path dir) {
    var model = new MetaModel("test", List.of(new MetaTable("PERSONNE", "Personne",
        List.of(new MetaColumn("NOM", "Nom", SqlType.STRING, "VARCHAR2", 10, null, null, true, false)),
        List.of(), List.of("NOM"), List.of("NOM"), List.of("NOM"), new MetaBadge("NOM", "Nom {value}"))),
        List.of(), "PERSONNE");
    MetaModelJson.write(model, dir.resolve("m.json"));
    assertThat(MetaModelJson.read(dir.resolve("m.json"))).isEqualTo(model);
  }

  @Test
  void linkId() {
    assertThat(MetaLink.idOf("BENEFICIAIRE", List.of("NUM_CTR"), "CONTRAT")).isEqualTo("BENEFICIAIRE(NUM_CTR)->CONTRAT");
    assertThat(MetaLink.idOf("CONTRAT", List.of("A", "B"), "PERSONNE")).isEqualTo("CONTRAT(A,B)->PERSONNE");
  }

  @Test
  void helpersAndNoDerivedProperties(@TempDir Path dir) throws Exception {
    var link = new MetaLink(MetaLink.idOf("CONTRAT", List.of("ASSURE_R_PERSONNE"), "PERSONNE"),
        "CONTRAT", List.of("ASSURE_R_PERSONNE"), "PERSONNE", List.of("ID_PERSONNE"),
        LinkKind.REFERENCE, LinkSource.NAMING_CONVENTION, 0.8);
    var personne = new MetaTable("PERSONNE", "Personne", List.of(), List.of(), List.of());
    var model = new MetaModel("test", List.of(personne), List.of(link), "PERSONNE");

    assertThat(model.table("PERSONNE")).contains(personne);
    assertThat(model.table("personne")).isEmpty();
    assertThat(model.linksFrom("CONTRAT")).containsExactly(link);
    assertThat(model.linksTo("PERSONNE")).containsExactly(link);
    assertThat(model.linksTo("CONTRAT")).isEmpty();

    MetaModelJson.write(model, dir.resolve("m.json"));
    var json = Files.readString(dir.resolve("m.json"));
    assertThat(json).doesNotContain("linksFrom", "linksTo", "\"table\"").contains("\n");
    assertThat(MetaModelJson.read(dir.resolve("m.json"))).isEqualTo(model);
  }

  @Test
  void ancienFormatSansRaccourcis(@TempDir Path dir) throws Exception {
    Files.writeString(dir.resolve("old.json"),
        "{\"source\":\"x\",\"tables\":[],\"links\":[],\"centralTable\":null}");
    MetaModel m = MetaModelJson.read(dir.resolve("old.json"));
    assertThat(m.shortcuts()).isEmpty();
    assertThat(m.seedHints().tables()).isEmpty();
  }

  @Test
  void roundTripRaccourcisEtIndications(@TempDir Path dir) {
    var model = new MetaModel("test", List.of(), List.of(), "P",
        List.of(new MetaShortcut(MetaShortcut.idOf("P", "V", "A", "B"), "P", "V", "A", "B", "C", "Contrats",
            List.of("D"))),
        new MetaSeedHints(java.util.Map.of("V", new MetaSeedHints.TableSeed("A", 1,
            java.util.Map.of("D", new MetaSeedHints.ColumnFake("code", List.of("X", "Y")))))));
    MetaModelJson.write(model, dir.resolve("m.json"));
    assertThat(MetaModelJson.read(dir.resolve("m.json"))).isEqualTo(model);
    assertThat(model.shortcutsFrom("P")).hasSize(1);
  }
}
