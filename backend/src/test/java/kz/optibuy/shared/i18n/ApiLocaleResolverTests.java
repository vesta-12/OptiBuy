package kz.optibuy.shared.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiLocaleResolverTests {

    private static ApiLocaleResolver resolver(ProfileLocaleProvider profile) {
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        if (profile != null) {
            factory.registerSingleton("profile", profile);
        }
        return new ApiLocaleResolver(factory.getBeanProvider(ProfileLocaleProvider.class));
    }

    private static MockHttpServletRequest request(String... headers) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        for (String header : headers) {
            request.addHeader("Accept-Language", header);
        }
        return request;
    }

    @ParameterizedTest(name = "[{0}] -> {1}")
    @CsvSource(delimiter = '|', value = {
        // one language
        "ru                                  | ru",
        "kk                                  | kk",
        "ru-RU                               | ru",
        "kk-KZ                               | kk",
        "KK                                  | kk",
        "kk-Cyrl-KZ                          | kk",
        // several: weights decide, the order decides between equal weights
        "kk-KZ,ru;q=0.8                      | kk",
        "ru;q=0.5,kk;q=0.9                   | kk",
        "ru,kk                               | ru",
        "kk,ru                               | kk",
        "ru;q=0.7,kk;q=0.7                   | ru",
        "kk;q=0.7,ru;q=0.7                   | kk",
        "kk ; q=0.5 , ru ; q=0.6             | ru",
        // what browsers really send
        "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7 | ru",
        "en-US,en;q=0.9,kk;q=0.8,ru;q=0.7    | kk",
        "kk-KZ,kk;q=0.9,ru-RU;q=0.8,ru;q=0.7,en-US;q=0.6,en;q=0.5 | kk",
        // nothing we support
        "en                                  | ru",
        "en-US,en;q=0.9,de;q=0.8             | ru",
        "*                                   | ru",
        "en,*;q=0.5                          | ru",
        // a substring is not a language
        "rus                                 | ru",
        "kkk                                 | ru",
        "tr-KK                               | ru",
        // exclusions
        "ru;q=0                              | kk",
        "kk;q=0                              | ru",
        "ru;q=0,kk                           | kk",
        "kk,ru;q=0                           | kk",
        "ru;q=0,en                           | kk",
        "ru;q=0,kk;q=0                       | ru",
        "*;q=0                               | ru",
        "*;q=0,kk                            | kk",
        "ru;q=0,*                            | kk",
        // q=0 on a region rules out that region only
        "ru-RU;q=0,ru                        | ru",
        "ru-RU;q=0                           | ru",
        // a bare q=0 rules out the language, even with a region of it listed
        "ru-RU,ru;q=0                        | kk",
        "kk-KZ,kk;q=0                        | ru",
        // the header contradicts itself: the exclusion wins
        "ru,ru;q=0                           | kk",
        // a malformed or empty element costs only itself
        "kk,,ru                              | kk",
        ",kk                                 | kk",
        "ru;q=abc,kk                         | kk",
        "zh_CN;q=0.9,kk;q=0.8                | kk",
        "kk;q=NaN,ru;q=0.1                   | ru",
        // malformed: as if there were no header
        "ru;q=abc                            | ru",
        "kk;q=2                              | ru",
        "kk;q=-1                             | ru",
        "!!!                                 | ru",
        ";;;                                 | ru",
        "kk;x=1;y                            | ru",
    })
    void chooses(String header, String expected) {
        assertThat(resolver(null).resolveLocale(request(header)).getLanguage()).isEqualTo(expected);
    }

    @Test
    void noHeaderMeansRussian() {
        assertThat(resolver(null).resolveLocale(request())).isEqualTo(ApiLanguages.RU);
    }

    @Test
    void anEmptyHeaderMeansRussian() {
        assertThat(resolver(null).resolveLocale(request(""))).isEqualTo(ApiLanguages.RU);
    }

    @Test
    void severalHeaderLinesAreOneList() {
        assertThat(resolver(null).resolveLocale(request("en;q=0.9", "kk;q=0.8"))).isEqualTo(ApiLanguages.KK);
    }

    @Test
    void aTabIsWhitespace() {
        assertThat(resolver(null).resolveLocale(request("\tkk,ru"))).isEqualTo(ApiLanguages.KK);
        assertThat(resolver(null).resolveLocale(request("ru;q=0.5,\tkk;q=0.9"))).isEqualTo(ApiLanguages.KK);
    }

    @Test
    void onlyTheStartOfALongHeaderIsRead() {
        assertThat(resolver(null).resolveLocale(request("en,".repeat(31) + "kk"))).isEqualTo(ApiLanguages.KK);
        assertThat(resolver(null).resolveLocale(request("en,".repeat(32) + "kk"))).isEqualTo(ApiLanguages.RU);
        assertThat(resolver(null).resolveLocale(request("_,".repeat(4000) + "kk"))).isEqualTo(ApiLanguages.RU);
    }

    @Test
    void theLanguageOfTheServerPlaysNoPart() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.ENGLISH);
            assertThat(resolver(null).resolveLocale(request("en"))).isEqualTo(ApiLanguages.RU);
        } finally {
            Locale.setDefault(before);
        }
    }

    // ---------------------------------------------------------------- the profile step

    @ParameterizedTest(name = "profile kk, [{0}] -> {1}")
    @CsvSource(delimiter = '|', value = {
        "ru       | ru",
        "ru-RU    | ru",
        "kk       | kk",
        "en       | kk",
        "*        | kk",
        "!!!      | kk",
        "kk;q=0   | ru",
        "ru;q=0   | kk",
    })
    void theProfileDecidesWhenTheHeaderDoesNot(String header, String expected) {
        assertThat(resolver(() -> Optional.of(ApiLanguages.KK)).resolveLocale(request(header)).getLanguage()).isEqualTo(expected);
    }

    @Test
    void theProfileAppliesWithoutAHeader() {
        assertThat(resolver(() -> Optional.of(ApiLanguages.KK)).resolveLocale(request())).isEqualTo(ApiLanguages.KK);
    }

    @Test
    void noLanguageInTheProfileMeansRussian() {
        assertThat(resolver(Optional::empty).resolveLocale(request("en"))).isEqualTo(ApiLanguages.RU);
    }

    @Test
    void aProfileLanguageWeDoNotSupportIsIgnored() {
        assertThat(resolver(() -> Optional.of(Locale.ENGLISH)).resolveLocale(request())).isEqualTo(ApiLanguages.RU);
    }

    @Test
    void aFailingProfileDoesNotBreakTheResponse() {
        ProfileLocaleProvider failing = () -> {
            throw new IllegalStateException("database is down");
        };

        assertThat(resolver(failing).resolveLocale(request())).isEqualTo(ApiLanguages.RU);
    }

    @Test
    void theProfileIsNotReadWhenTheHeaderDecides() {
        AtomicInteger reads = new AtomicInteger();

        resolver(() -> {
            reads.incrementAndGet();
            return Optional.of(ApiLanguages.KK);
        }).resolveLocale(request("ru"));

        assertThat(reads).hasValue(0);
    }

    @Test
    void theProfileIsReadOncePerRequest() {
        AtomicInteger reads = new AtomicInteger();
        ApiLocaleResolver resolver = resolver(() -> {
            reads.incrementAndGet();
            return Optional.of(ApiLanguages.KK);
        });
        MockHttpServletRequest request = request("en");

        resolver.resolveLocale(request);
        resolver.resolveLocale(request);

        assertThat(reads).hasValue(1);
    }

    @Test
    void aFailingProfileStillRespectsTheExclusion() {
        ApiLocaleResolver resolver = resolver(() -> {
            throw new IllegalStateException("database is down");
        });
        MockHttpServletRequest request = request("ru;q=0");

        assertThat(resolver.resolveLocale(request)).isEqualTo(ApiLanguages.KK);
        assertThat(resolver.resolveLocale(request)).isEqualTo(ApiLanguages.KK);
    }

    @Test
    void whenEverythingIsExcludedTheProfileDoesNotDecide() {
        assertThat(resolver(() -> Optional.of(ApiLanguages.KK)).resolveLocale(request("ru;q=0,kk;q=0"))).isEqualTo(ApiLanguages.RU);
    }

    /** With the database down, every read could wait for a timeout. */
    @Test
    void aFailingProfileIsAskedOncePerRequest() {
        AtomicInteger reads = new AtomicInteger();
        ApiLocaleResolver resolver = resolver(() -> {
            reads.incrementAndGet();
            throw new IllegalStateException("database is down");
        });
        MockHttpServletRequest request = request();

        assertThat(resolver.resolveLocale(request)).isEqualTo(ApiLanguages.RU);
        assertThat(resolver.resolveLocale(request)).isEqualTo(ApiLanguages.RU);

        assertThat(reads).hasValue(1);
    }

    @Test
    void aProfileLanguageTheHeaderExcludesIsReadOncePerRequest() {
        AtomicInteger reads = new AtomicInteger();
        ApiLocaleResolver resolver = resolver(() -> {
            reads.incrementAndGet();
            return Optional.of(ApiLanguages.KK);
        });
        MockHttpServletRequest request = request("kk;q=0");

        assertThat(resolver.resolveLocale(request)).isEqualTo(ApiLanguages.RU);
        assertThat(resolver.resolveLocale(request)).isEqualTo(ApiLanguages.RU);

        assertThat(reads).hasValue(1);
    }

    /** The request that logs the user in: nothing in the profile before, a language after. */
    @Test
    void anEmptyProfileIsNotKeptForTheRequest() {
        AtomicReference<Optional<Locale>> saved = new AtomicReference<>(Optional.empty());
        ApiLocaleResolver resolver = resolver(saved::get);
        MockHttpServletRequest request = request();

        assertThat(resolver.resolveLocale(request)).isEqualTo(ApiLanguages.RU);
        saved.set(Optional.of(ApiLanguages.KK));

        assertThat(resolver.resolveLocale(request)).isEqualTo(ApiLanguages.KK);
    }

    @Test
    void severalProvidersDoNotBreakTheResponse() {
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        factory.registerSingleton("one", (ProfileLocaleProvider) () -> Optional.of(ApiLanguages.KK));
        factory.registerSingleton("two", (ProfileLocaleProvider) () -> Optional.of(ApiLanguages.KK));

        assertThat(new ApiLocaleResolver(factory.getBeanProvider(ProfileLocaleProvider.class)).resolveLocale(request()))
                .isEqualTo(ApiLanguages.RU);
    }

    @Test
    void theLanguageCannotBeSetThroughTheResolver() {
        assertThatThrownBy(() -> resolver(null).setLocale(request(), new MockHttpServletResponse(), ApiLanguages.KK))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
