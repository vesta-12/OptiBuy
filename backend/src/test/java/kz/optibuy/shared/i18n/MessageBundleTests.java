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

    /** Modules declare their own codes as constants named after their value. */
    @Test
    void everyModuleErrorCodeHasARussianText() throws IllegalAccessException {
        Set<String> codes = new TreeSet<>();
        for (JavaClass javaClass : PRODUCTION) {
            if (javaClass.getPackageName().startsWith("kz.optibuy.shared")) {
                continue;
            }
            for (Field field : javaClass.reflect().getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) && Modifier.isPublic(field.getModifiers())
                        && field.getType() == String.class && field.getName().equals(field.get(null))) {
                    codes.add(field.getName());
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
        try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
            for (Path source : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
                Matcher matcher = named.matcher(Files.readString(source));
                while (matcher.find()) {
                    keys.add(matcher.group(1));
                }
            }
        }

        assertThat(keys).contains("NOT_FOUND.organization", "INVALID_SORT.allowed", "ACCESS_DENIED.cors", "VALIDATION.typeMismatch");
        assertThat(ru.stringPropertyNames()).containsAll(keys);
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
