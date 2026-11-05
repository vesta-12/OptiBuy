package kz.optibuy.shared.i18n;

import java.util.Locale;
import java.util.Optional;

/**
 * The language saved in the current user's profile, used when {@code Accept-Language} does not
 * decide. {@code shared} cannot know about accounts, so {@code identity} implements this.
 * <p>
 * Nothing implements it yet: accounts get a language in {@code B1-02}. Until then the step is skipped
 * and the fallback is Russian.
 * <p>
 * The resolver keeps a supported language it got for the rest of the request, so a change of the language
 * in the same request does not show until the next one. Any other answer is not kept and may be asked for many
 * times in a request, so an empty answer has to stay cheap for everyone, a logged-in user without a language too:
 * read it from the principal, not with a query.
 */
public interface ProfileLocaleProvider {

    /** Empty for an anonymous request or a profile without a language. */
    Optional<Locale> current();
}
