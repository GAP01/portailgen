package fr.portailgen.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class RowIdTest {

  @Test
  void roundTripSpecialChars() {
    var v = List.<Object>of("CTR/2024~01 %é", 3);
    assertThat(RowId.decode(RowId.encode(v))).containsExactly("CTR/2024~01 %é", "3");
    assertThat(RowId.encode(v)).matches("[A-Za-z0-9_-]+");
  }

  @Test
  void temporalValuesAreEncodedAsIso() {
    var ts = java.sql.Timestamp.valueOf("2024-01-01 10:00:00");
    var d = java.sql.Date.valueOf("2024-02-03");
    assertThat(RowId.decode(RowId.encode(List.<Object>of(ts, d))))
        .containsExactly("2024-01-01T10:00", "2024-02-03");
  }

  @Test
  void malformedInputIsRejected() {
    assertThatThrownBy(() -> RowId.decode("!!!")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> RowId.decode("YWJj")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> RowId.decode("")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> RowId.decode(null)).isInstanceOf(IllegalArgumentException.class);
  }
}
