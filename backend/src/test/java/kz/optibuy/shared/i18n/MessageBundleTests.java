package kz.optibuy.shared.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import jakarta.validation.Constraint;
import jakarta.validation.constraints.Size;

import kz.optibuy.shared.api.ErrorCodes;

/**
 * A key missing in Russian would reach a client only as a generic text, so it has to be caught here.
 * The tests find what is in use from the code itself and do not rely on a list kept by hand.
 */
class MessageBundleTests {

    private static final JavaClasses PRODUCTION = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("kz.optibuy");

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d+)[^}]*}");

    /** The code argument of a factory call, whatever it is: a literal, a constant, a variable. */
    private static final Pattern FACTORY_CODE = Pattern.compile("ApiException\\s*\\.\\s*(?:badRequest|conflict|gone)\\(\\s*([^,)\\s]+)"
            + "|ApiException\\s*\\.\\s*of\\(\\s*[^,]+,\\s*([^,)\\s]+)");

    private static final Pattern MESSAGE_KEY = Pattern.compile("[.\\s]withMessage\\(\\s*\"([^\"]+)\"\\s*[,)]");

    private static final Pattern NOT_A_LITERAL_KEY = Pattern.compile("[.\\s]withMessage\\((?!\\s*\"[^\"]*\"\\s*[,)])");

    private final Properties ru = load("messages_ru.properties");
    private final Properties kk = load("messages_kk.properties");

    /** Kazakh keys without a text yet. Update it when a translation is added: it is not a target to hide. */
    private static final Set<String> NOT_TRANSLATED_TO_KAZAKH = Set.of("IDEMPOTENCY_KEY_REUSED");

    // ---------------------------------------------------------------- what the code uses has a Russian text

    @Test
    void everyGeneralErrorCodeHasARussianText() throws IllegalAccessException {
        for (Field field : ErrorCodes.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
                assertThat(ru).as("code %s", field.getName()).containsKey(field.get(null));
            }
        }
    }

    /** Modules declare their own codes as constants named after their value, public or not. */
    @Test
    void everyModuleErrorCodeHasARussianText() throws IllegalAccessException {
        Set<String> codes = new TreeSet<>();
        for (JavaClass javaClass : PRODUCTION) {
            if (javaClass.getPackageName().startsWith("kz.optibuy.shared")) {
                continue;
            }
            for (Field field : javaClass.reflect().getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
                    field.setAccessible(true);
                    if (field.getName().equals(field.get(null))) {
                        codes.add(field.getName());
                    }
                }
            }
        }

        assertThat(codes).contains("EMAIL_TAKEN", "ALREADY_MEMBER", "LAST_OWNER");
        assertThat(ru.stringPropertyNames()).containsAll(codes);
    }

    @Test
    void everyKeyNamedInTheCodeHasARussianText() throws IOException {
        Pattern named = Pattern.compile("(?:withMessage|text|messages\\.text)\\(\\s*\"([^\"]+)\"");
        Set<String> keys = new TreeSet<>();
        for (String source : mainSources()) {
            Matcher matcher = named.matcher(source);
            while (matcher.find()) {
                keys.add(matcher.group(1));
            }
        }

        assertThat(keys).contains("NOT_FOUND.organization", "INVALID_SORT.allowed", "ACCESS_DENIED.cors", "VALIDATION.typeMismatch");
        assertThat(ru.stringPropertyNames()).containsAll(keys);
    }

    /**
     * A code goes into a factory call as a literal or as a constant named after its value. Anything else
     * (a variable, a constant with another name) fails here, because no check could see its value.
     */
    @Test
    void everyCodeInAFactoryCallHasARussianText() throws IOException {
        Set<String> codes = new TreeSet<>();
        for (String source : mainSources()) {
            codes.addAll(factoryCodes(source));
        }

        assertThat(codes).contains("EMAIL_TAKEN", "INVALID_SORT");
        assertThat(ru.stringPropertyNames()).containsAll(codes);
    }

    @Test
    void theSearchFindsACodeHoweverItIsWritten() {
        assertThat(factoryCodes("ApiException.conflict(\"A_CODE\", \"text\")")).containsExactly("A_CODE");
        assertThat(factoryCodes("ApiException.of(HttpStatus.GONE,\n    \"A_CODE\", \"text\")")).containsExactly("A_CODE");
        assertThat(factoryCodes("ApiException\n    .gone(ErrorCodes.A_CODE, \"text\")")).containsExactly("A_CODE");
        assertThat(factoryCodes("ApiException.badRequest(someVariable, \"text\")")).containsExactly("someVariable");
        assertThat(factoryCodes("ApiException.notFound(\"text\")")).isEmpty();
    }

    /** A key in a variable could not be checked in the tests here, so that is not allowed. */
    @Test
    void aMessageKeyIsAlwaysALiteral() throws IOException {
        for (String source : mainSources()) {
            if (!source.contains("final class ApiException")) {
                assertThat(NOT_A_LITERAL_KEY.matcher(source).find()).as(source.lines().findFirst().orElse("")).isFalse();
            }
        }
    }

    @Test
    void theSearchFindsAKeyThatIsNotALiteral() {
        assertThat(NOT_A_LITERAL_KEY.matcher(".withMessage(\"KEY.a\")").find()).isFalse();
        assertThat(NOT_A_LITERAL_KEY.matcher(".withMessage(\n    \"KEY.a\", value)").find()).isFalse();
        assertThat(NOT_A_LITERAL_KEY.matcher(".withMessage(KEY)").find()).isTrue();
        assertThat(NOT_A_LITERAL_KEY.matcher(".withMessage(\"KEY.\" + suffix)").find()).isTrue();
    }

    /** With too few arguments the client would see the {0} of the template. */
    @Test
    void everyMessageKeyGetsTheArgumentsItsTextUses() throws IOException {
        Set<String> checked = new TreeSet<>();
        for (String source : mainSources()) {
            Matcher matcher = MESSAGE_KEY.matcher(source);
            while (matcher.find()) {
                String key = matcher.group(1);
                assertThat(argumentsAfterTheKey(source, matcher.start(1) - 1)).as(key).isEqualTo(argumentCount(ru.getProperty(key)));
                checked.add(key);
            }
        }

        assertThat(checked).contains("NOT_FOUND.organization", "INVALID_SORT.allowed");
    }

    @Test
    void theArgumentsOfACallAreCounted() {
        assertThat(argumentsAfterTheKey("\"K\")", 0)).isZero();
        assertThat(argumentsAfterTheKey("\"K\", a, f(b, \"x,y)\"), new int[] {1, 2}) rest", 0)).isEqualTo(3);
    }

    /**
     * {@code Size} says "at most". A minimum reads wrong with it, so a field with a minimum needs its own
     * text in both languages, and with a maximum alone it uses the common one.
     */
    @Test
    void aSizeTextFitsTheConstraint() {
        for (JavaClass javaClass : PRODUCTION) {
            for (Field field : javaClass.reflect().getDeclaredFields()) {
                Size size = field.getAnnotation(Size.class);
                if (size != null) {
                    String key = "Size." + field.getName();
                    if (size.min() > 0) {
                        assertThat(ru).as("%s.%s", javaClass.getSimpleName(), field.getName()).containsKey(key);
                        assertThat(kk).as("%s.%s", javaClass.getSimpleName(), field.getName()).containsKey(key);
                    } else {
                        assertThat(ru).as("%s.%s", javaClass.getSimpleName(), field.getName()).doesNotContainKey(key);
                    }
                }
            }
        }
    }

    @Test
    void everyConstraintOnARequestHasARussianText() {
        Set<String> constraints = new TreeSet<>();
        for (JavaClass javaClass : PRODUCTION) {
            Class<?> type = javaClass.reflect();
            for (Field field : type.getDeclaredFields()) {
                for (Annotation annotation : field.getAnnotations()) {
                    if (annotation.annotationType().isAnnotationPresent(Constraint.class)) {
                        constraints.add(annotation.annotationType().getSimpleName());
                    }
                }
            }
        }

        assertThat(constraints).contains("NotBlank", "NotNull", "Email", "Size", "Utf8MaxBytes");
        assertThat(ru.stringPropertyNames()).containsAll(constraints);
    }

    // ---------------------------------------------------------------- the bundles themselves

    @Test
    void noTextIsBlankAndEveryTextIsInCyrillic() {
        for (Properties bundle : List.of(ru, kk)) {
            for (String key : bundle.stringPropertyNames()) {
                assertThat(bundle.getProperty(key)).as(key).isNotBlank().containsPattern("\\p{IsCyrillic}");
            }
        }
    }

    @Test
    void everyPatternIsValid() {
        for (Properties bundle : List.of(ru, kk)) {
            for (String key : bundle.stringPropertyNames()) {
                String text = bundle.getProperty(key);
                if (text.contains("{")) {
                    new MessageFormat(text);
                }
            }
        }
    }

    /** In a text with arguments a lone apostrophe swallows what follows, and in one without it does not. */
    @Test
    void noTextHasAnApostrophe() {
        for (Properties bundle : List.of(ru, kk)) {
            for (String key : bundle.stringPropertyNames()) {
                assertThat(bundle.getProperty(key)).as(key).doesNotContain("'");
            }
        }
    }

    @Test
    void kazakhHasNoKeysRussianDoesNotHave() {
        assertThat(ru.stringPropertyNames()).containsAll(kk.stringPropertyNames());
    }

    @Test
    void translationsUseTheSameArguments() {
        for (String key : kk.stringPropertyNames()) {
            assertThat(placeholders(kk.getProperty(key))).as(key).isEqualTo(placeholders(ru.getProperty(key)));
        }
    }

    @Test
    void theKeysWithoutAKazakhTextAreKnown() {
        Set<String> missing = new TreeSet<>(ru.stringPropertyNames());
        missing.removeAll(kk.stringPropertyNames());

        assertThat(missing).isEqualTo(new TreeSet<>(NOT_TRANSLATED_TO_KAZAKH));
    }

    @Test
    void lettersSurviveTheEncodingOnTheWayThroughTheMessageSource() {
        assertThat(LocalizationConfig.messageSource().getMessage("ACCESS_DENIED", null, ApiLanguages.KK))
                .isEqualTo("Қол жеткізуге тыйым салынған");
        assertThat(LocalizationConfig.messageSource().getMessage("ACCESS_DENIED", null, ApiLanguages.RU))
                .isEqualTo("Доступ запрещён");
    }

    private static List<String> factoryCodes(String source) {
        List<String> codes = new java.util.ArrayList<>();
        Matcher matcher = FACTORY_CODE.matcher(source);
        while (matcher.find()) {
            String argument = (matcher.group(1) != null ? matcher.group(1) : matcher.group(2)).replace("\"", "");
            codes.add(argument.substring(argument.lastIndexOf('.') + 1));
        }
        return codes;
    }

    /** {@code from} is the opening quote of the key. Enough for how the calls are written: a char literal of a comma would miscount and fail the test. */
    private static int argumentsAfterTheKey(String source, int from) {
        int depth = 0;
        int commas = 0;
        boolean quoted = false;
        for (int i = from; ; i++) {
            char c = source.charAt(i);
            if (quoted && c == '\\') {
                i++;
            } else if (c == '"') {
                quoted = !quoted;
            } else if (!quoted && "([{".indexOf(c) >= 0) {
                depth++;
            } else if (!quoted && ")]}".indexOf(c) >= 0) {
                if (depth == 0) {
                    return commas;
                }
                depth--;
            } else if (!quoted && c == ',' && depth == 0) {
                commas++;
            }
        }
    }

    private static int argumentCount(String text) {
        Matcher matcher = PLACEHOLDER.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count = Math.max(count, Integer.parseInt(matcher.group(1)) + 1);
        }
        return count;
    }

    private static List<String> mainSources() throws IOException {
        try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
            List<String> texts = new java.util.ArrayList<>();
            for (Path source : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
                texts.add(Files.readString(source));
            }
            return texts;
        }
    }

    private static Set<String> placeholders(String text) {
        Set<String> found = new TreeSet<>();
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group());
        }
        return found;
    }

    private static Properties load(String name) {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(new ClassPathResource(name).getInputStream(), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return properties;
    }
}
