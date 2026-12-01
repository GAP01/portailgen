package fr.portailgen.core.mcd;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class McdTypeRuleTest {

  @ParameterizedTest
  @CsvSource({
    "PER_VNOM,V", "STIRCNUMSOC,C", "DEMRIEXTSOCVIE,I", "ADRRVPRMLGNADR,V", "STIFMONITRCPL,F",
    "DEM_DDATFIN,D", "DEM_EACCNEC,E", "STI_IIDE,I"
  })
  void lettreDeType(String column, String expected) {
    assertThat(McdTypeRule.typeLetter(column)).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({"TRC_AUTO", "PHY_NSTATUSPER", "AB"})
  void repli(String column) {
    assertThat(McdTypeRule.typeLetter(column)).isNull();
  }
}
