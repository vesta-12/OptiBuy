package kz.optibuy.shared.measure;

import java.math.BigInteger;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import kz.optibuy.shared.money.InvalidValueException;

/**
 * What one package holds: {@code innerCount} items of {@code content} each. A crate of 6 × 1 L is
 * {@code (CRATE, 6, 1 L)}, a bag of 25 kg is {@code (BAG, 1, 25 KG)}. The total of one package is
 * {@code innerCount × content}.
 * <p>
 * Packages are bought whole, so {@link #totalOf} takes a whole number of them. The {@code label} is text
 * for people and nothing is read from it.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PackSpec(PackKind kind, int innerCount, Quantity content, String label) {

    public PackSpec {
        if (kind == null) {
            throw new InvalidValueException("kind", "A package must have a kind");
        }
        if (innerCount < 1) {
            throw new InvalidValueException("innerCount", "A package holds at least one item, got " + innerCount);
        }
        if (content == null || !content.isPositive()) {
            throw new InvalidValueException("content", "A package must hold a positive quantity, got " + content);
        }
        if (label != null && label.isBlank()) {
            throw new InvalidValueException("label", "An unknown label is null, not an empty string");
        }
        // a package whose total is out of the limits of Quantity must not exist at all
        try {
            content.multiply(innerCount);
        } catch (InvalidValueException e) {
            // the error of Quantity names its own field, and a client has no such field here
            throw new InvalidValueException("innerCount", "The total of a package is too large: " + innerCount + " x " + content);
        }
    }

    public static PackSpec of(PackKind kind, int innerCount, Quantity content) {
        return new PackSpec(kind, innerCount, content, null);
    }

    /** A number like 6.5 or "6" must not turn into 6, and a missing one must not turn into 0. */
    @JsonCreator
    private static PackSpec fromJson(@JsonProperty("kind") PackKind kind, @JsonProperty("innerCount") Object innerCount,
            @JsonProperty("content") Quantity content, @JsonProperty("label") String label) {
        if (innerCount instanceof Integer count) {
            return new PackSpec(kind, count, content, label);
        }
        if (innerCount == null || innerCount instanceof Long || innerCount instanceof BigInteger) {
            throw new InvalidValueException("innerCount", "A package must say how many items it holds, within an int");
        }
        throw new IllegalArgumentException("innerCount must be a whole JSON number");
    }

    /** The quantity in one package. */
    public Quantity total() {
        return content.multiply(innerCount);
    }

    /** The quantity in a number of whole packages. */
    public Quantity totalOf(long packs) {
        if (packs < 1) {
            throw new IllegalArgumentException("At least one package, got " + packs);
        }
        return total().multiply(packs);
    }
}
