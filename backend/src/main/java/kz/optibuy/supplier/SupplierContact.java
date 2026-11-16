package kz.optibuy.supplier;

/**
 * A way to reach a supplier ({@code Contact} of {@code docs/api/03-catalog.md}). {@code kind} is one of
 * {@code WHATSAPP|PHONE|EMAIL|TELEGRAM|WEBSITE|INSTAGRAM}; {@code value} is a phone in E.164, an e-mail, an
 * {@code @username} or a link; {@code label} is {@code null} when there is none.
 */
public record SupplierContact(String kind, String value, String label, boolean preferred) {
}
