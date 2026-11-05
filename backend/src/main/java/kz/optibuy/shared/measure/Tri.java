package kz.optibuy.shared.measure;

import com.fasterxml.jackson.annotation.JsonCreator;

/** Yes, no, or we do not know. {@code UNKNOWN} is not {@code NO}. */
public enum Tri {
    YES, NO, UNKNOWN;

    /** By code only: on its own Jackson reads {@code 0} and {@code "0"} as the first constant. */
    @JsonCreator
    private static Tri fromJson(String code) {
        return valueOf(code);
    }
}
