package fr.portailgen.core.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaColumnTest {

  private final MetaColumn col = new MetaColumn("F", "F", SqlType.DECIMAL, "NUMBER", null, null, null, true, false,
      Map.of("1", "Oui", "0", "Non", "1.5", "Demi"));

  @Test
  void decimalMatchesCodeWithoutTrailingZeros() {
    assertThat(col.codeLabel(new BigDecimal("1.00"))).isEqualTo("Oui");
    assertThat(col.codeLabel(new BigDecimal("0.0"))).isEqualTo("Non");
    assertThat(col.codeLabel(new BigDecimal("1.50"))).isEqualTo("Demi");
    assertThat(col.codeLabel(new BigDecimal("2.00"))).isNull();
  }

  @Test
  void otherValuesUseStringValueOf() {
    assertThat(col.codeLabel(1L)).isEqualTo("Oui");
    assertThat(col.codeLabel("1")).isEqualTo("Oui");
    assertThat(col.codeLabel(null)).isNull();
  }
}
