package kz.optibuy;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import kz.optibuy.shared.geo.GeoTestConfiguration;
import kz.optibuy.sourcing.SourcingTestConfiguration;

/**
 * Full application context on the real filter chain (MockMvc), with PostgreSQL 18 from
 * Testcontainers and the production Flyway migrations. All tests that use it share one context.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, SourcingTestConfiguration.class, GeoTestConfiguration.class})
public @interface IntegrationTest {
}
