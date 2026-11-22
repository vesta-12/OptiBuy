package kz.optibuy.shared.geo;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/** The box of Almaty (D-37): defined once in Java, mirrored in the migration; the test keeps them equal. */
class AlmatyAreaTests {

    @Test
    void theMigrationHasTheSameBoxAsTheConstant() throws Exception {
        String sql = Files.readString(Path.of("src/main/resources/db/migration/V015__supplier_address.sql"), StandardCharsets.UTF_8);

        assertThat(sql).contains("address_lat BETWEEN " + AlmatyArea.MIN_LAT.toPlainString() + " AND " + AlmatyArea.MAX_LAT.toPlainString())
                .contains("address_lng BETWEEN " + AlmatyArea.MIN_LNG.toPlainString() + " AND " + AlmatyArea.MAX_LNG.toPlainString());
    }

    @Test
    void containsCityCenterAndNotAstanaOrHalfAPoint() {
        assertThat(AlmatyArea.contains(new BigDecimal("43.238949"), new BigDecimal("76.889709"))).isTrue();
        assertThat(AlmatyArea.contains(new BigDecimal("51.1694"), new BigDecimal("71.4491"))).isFalse();
        assertThat(AlmatyArea.contains(new BigDecimal("43.2"), null)).isFalse();
        assertThat(AlmatyArea.contains(AlmatyArea.MIN_LAT, AlmatyArea.MAX_LNG)).isTrue();
    }
}
