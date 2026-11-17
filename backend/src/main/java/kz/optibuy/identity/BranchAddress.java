package kz.optibuy.identity;

import java.math.BigDecimal;

/** The address of a branch as other modules see it (M-09: the snapshot of a purchase). {@code unit}, {@code comment} and the point may be null. */
public record BranchAddress(String city, String street, String building, String unit, String comment, BigDecimal latitude,
        BigDecimal longitude) {
}
