package kz.optibuy.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.util.ClassUtils;

/**
 * The naming policy of {@code db/migration}. No database needed. CI runs these on the merge result
 * of a pull request, so a branch that took a version number already on {@code main} fails here. A
 * pull request is not re-checked when {@code main} moves after its last run; then the push build
 * of {@code main} is what fails.
 */
class MigrationFilesTests {

    private static final Pattern NAME = Pattern.compile("V(\\d{3})__[a-z0-9_]+\\.sql");

    /** What the policy says about a set of file names; empty means they follow it. */
    static List<String> violations(List<String> names) {
        List<String> violations = new ArrayList<>();
        List<Integer> versions = new ArrayList<>();
        for (String name : names) {
            Matcher matcher = NAME.matcher(name);
            if (matcher.matches()) {
                versions.add(Integer.valueOf(matcher.group(1)));
            } else {
                violations.add("bad name: " + name);
            }
        }
        versions.sort(null);
        for (int i = 0; i < versions.size(); i++) {
            if (versions.get(i) != i + 1) {
                violations.add("versions must be 1, 2, 3… without gaps or duplicates, got " + versions);
                break;
            }
        }
        return violations;
    }

    @Test
    void theMigrationsFollowThePolicy() throws IOException {
        assertThat(migrations()).extracting(Resource::getFilename).contains("V001__spring_session.sql", "V002__identity.sql");
        assertThat(violations(migrations().stream().map(Resource::getFilename).toList())).isEmpty();
    }

    @Test
    void thePolicyCatchesWhatItShould() {
        assertThat(violations(List.of("V001__a.sql", "V002__b.sql"))).isEmpty();
        assertThat(violations(List.of("V001__a.sql", "V001__b.sql"))).as("same version from two branches").isNotEmpty();
        assertThat(violations(List.of("V001__a.sql", "V003__b.sql"))).as("gap").isNotEmpty();
        assertThat(violations(List.of("V002__a.sql"))).as("does not start at 1").isNotEmpty();
        assertThat(violations(List.of("V1__a.sql"))).as("no padding").isNotEmpty();
        assertThat(violations(List.of("V001_a.sql"))).as("one underscore").isNotEmpty();
        assertThat(violations(List.of("V001__A-b.sql"))).as("description").isNotEmpty();
        assertThat(violations(List.of("U001__a.sql"))).as("undo migration").isNotEmpty();
        assertThat(violations(List.of("R__a.sql"))).as("repeatable migration").isNotEmpty();
        assertThat(violations(List.of("001-a.sql"))).as("Liquibase-era name").isNotEmpty();
    }

    @Test
    void noLiquibaseDirectiveIsLeftInTheMigrations() throws IOException {
        for (Resource migration : migrations()) {
            String sql = migration.getContentAsString(StandardCharsets.UTF_8);

            assertThat(sql).as(migration.getFilename()).doesNotContainPattern("(?im)^\\s*--\\s*(liquibase|changeset|rollback|comment:)");
        }
    }

    @Test
    void liquibaseIsGone() {
        assertThat(ClassUtils.isPresent("liquibase.Liquibase", getClass().getClassLoader())).isFalse();
        assertThat(new ClassPathResource("db/changelog/db.changelog-master.yaml").exists()).isFalse();
    }

    private static List<Resource> migrations() throws IOException {
        return Arrays.stream(new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/*"))
                .filter(resource -> Objects.nonNull(resource.getFilename()))
                .toList();
    }
}
