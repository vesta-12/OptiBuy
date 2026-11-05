package kz.optibuy.shared.measure;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * The form of a package ({@code D-16}). It says nothing about what is inside: a {@code BOTTLE} can hold
 * litres or kilograms, and {@code BUNCH} here is not the unit {@link MeasureUnit#BUNCH}.
 */
public enum PackKind {
    PIECE, PACK, BOX, CRATE, BAG, BOTTLE, CAN, JAR, BUNCH, BUNDLE;

    /** By code only: on its own Jackson reads {@code 0} and {@code "0"} as the first constant. */
    @JsonCreator
    private static PackKind fromJson(String code) {
        return valueOf(code);
    }
}
