package kz.optibuy.files;

import com.fasterxml.jackson.annotation.JsonCreator;

/** What a file is for ({@code docs/api/07-files.md}). Only {@link #PRODUCT_IMAGE} can be uploaded so far (D-32). */
public enum FilePurpose {
    DOCUMENT, VERIFICATION, PRICE_LIST, LOGO, PRODUCT_IMAGE;

    /** By name only: on its own Jackson reads {@code 0} and {@code "0"} as the first constant. */
    @JsonCreator
    private static FilePurpose fromJson(String name) {
        return valueOf(name);
    }
}
