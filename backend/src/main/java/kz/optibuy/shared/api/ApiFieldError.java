package kz.optibuy.shared.api;

/** One entry of the {@code errors} array of a validation problem. */
public record ApiFieldError(String field, String message) {
}
