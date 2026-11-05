package kz.optibuy.shared.i18n;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The languages the API answers in ({@code D-17}). */
public final class ApiLanguages {

    public static final Locale RU = Locale.of("ru");
    public static final Locale KK = Locale.of("kk");
    public static final Locale DEFAULT = RU;

    /** In the order they are tried when nothing else decides. */
    static final List<Locale> ALL = List.of(RU, KK);

    private ApiLanguages() {
    }

    /** The supported language with this primary subtag, in any letter case. */
    static Optional<Locale> of(String primarySubtag) {
        return ALL.stream().filter(language -> language.getLanguage().equalsIgnoreCase(primarySubtag)).findFirst();
    }
}
