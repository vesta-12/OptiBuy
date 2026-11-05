package kz.optibuy.shared.i18n;

import java.util.Locale;
import java.util.Optional;

/**
 * The language saved in the current user's profile, used when {@code Accept-Language} does not
 * decide. {@code shared} cannot know about accounts, so {@code identity} implements this.
 * <p>
 * Nothing implements it yet: accounts get a language in {@code B1-02}. Until then the step is skipped
 * and the fallback is Russian.
 */
public interface ProfileLocaleProvider {

    /** Empty for an anonymous request or a profile without a language. */
    Optional<Locale> current();
}
