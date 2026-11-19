package kz.optibuy.files.service;

/** The name of an uploaded file as it is shown and stored: no path, no control characters, a sane length. */
final class FileNames {

    private static final int MAX_LENGTH = 200;

    private FileNames() {
    }

    /**
     * @param original what the client sent, possibly {@code null} or a whole path
     * @param contentType the detected type, for the name that has to be made up when nothing usable is left
     */
    static String clean(String original, String contentType) {
        String name = original == null ? "" : original;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = name.substring(slash + 1);
        StringBuilder kept = new StringBuilder();
        name.codePoints().forEach(point -> {
            int type = Character.getType(point);
            boolean unwanted = type == Character.CONTROL || type == Character.FORMAT || type == Character.PRIVATE_USE
                    || type == Character.SURROGATE || type == Character.UNASSIGNED || point == '<' || point == '>'
                    || point == '"' || point == ':' || point == '*' || point == '?' || point == '|';
            kept.appendCodePoint(unwanted ? ' ' : point);
        });
        String cleaned = kept.toString().replaceAll("\\s+", " ").strip();
        cleaned = cleaned.replaceAll("^\\.+", "");
        if (cleaned.length() > MAX_LENGTH) {
            cleaned = cleaned.substring(0, MAX_LENGTH).strip();
        }
        return cleaned.isEmpty() ? "image" + ImageSniffer.extensionOf(contentType) : cleaned;
    }
}
