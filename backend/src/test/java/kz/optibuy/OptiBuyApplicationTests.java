package kz.optibuy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OptiBuyApplicationTests {

    @Autowired
    ConfigurableApplicationContext context;

    @Test
    void contextLoads() {
    }

    /** With this off, a cycle between beans stops the application instead of being worked around. */
    @Test
    void circularReferencesAreForbidden() {
        assertThat(context.getBeanFactory()).isInstanceOfSatisfying(AbstractAutowireCapableBeanFactory.class,
                factory -> assertThat(factory.isAllowCircularReferences()).isFalse());
    }
}
