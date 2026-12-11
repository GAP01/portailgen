package fr.portailgen.core.overrides;

import static org.assertj.core.api.Assertions.assertThat;

import fr.portailgen.core.overrides.Correction.*;
import java.io.StringReader;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LabelCsvImportTest {

  private static LabelCsvImport.Result read(String s) {
    return LabelCsvImport.read(new StringReader(s));
  }

  @Test
  void libellesColonnesEtTable() {
    var r = read("table;colonne;libellé\nPERSONNE;;Personne\nPERSONNE;NOM;Nom\nCONTRAT;NUM;Numéro\n");
    assertThat(r.rejected()).isEmpty();
    assertThat(r.corrections()).containsExactly(new TableLabel("PERSONNE", "Personne"),
        new ColumnLabel("PERSONNE", "NOM", "Nom"), new ColumnLabel("CONTRAT", "NUM", "Numéro"));
  }

  @Test
  void separateurVirguleEtEnTeteSansAccent() {
    var r = read("Table,Colonne,Libelle\nT,C,\"Un, deux\"\n");
    assertThat(r.corrections()).containsExactly(new ColumnLabel("T", "C", "Un, deux"));
  }

  @Test
  void bom() {
    var r = read("\uFEFFtable;colonne;libellé\nT;C;L\n");
    assertThat(r.corrections()).containsExactly(new ColumnLabel("T", "C", "L"));
  }

  @Test
  void ligneInvalideRejetee() {
    var r = read("table;colonne;libellé\nT;C;L\nT;C\n");
    assertThat(r.corrections()).hasSize(1);
    assertThat(r.rejected()).hasSize(1);
    assertThat(r.rejected().get(0)).contains("3");
  }

  @Test
  void codes() {
    var r = read("table;colonne;code;libellé\nT;C;0;Non\nT;C;1;Oui\nT;D;A;Autre\n");
    assertThat(r.rejected()).isEmpty();
    assertThat(r.corrections()).hasSize(2);
    ColumnCodes cc = (ColumnCodes) r.corrections().get(0);
    assertThat(cc.codes()).isEqualTo(Map.of("0", "Non", "1", "Oui"));
    assertThat(cc.codes().keySet()).containsExactly("0", "1");
    assertThat(((ColumnCodes) r.corrections().get(1)).column()).isEqualTo("D");
  }
}
