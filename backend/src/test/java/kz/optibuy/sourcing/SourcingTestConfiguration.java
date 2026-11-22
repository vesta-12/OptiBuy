package kz.optibuy.sourcing;

import java.util.Optional;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import kz.optibuy.sourcing.service.source.PageFetcher;

/**
 * The search of the tests has no network: a fake source that is on, and a page fetcher that reads nothing. Imported by
 * {@code @IntegrationTest} and by the real-HTTP route test, so that the routes of {@code sourcing} have a source to answer with.
 * The real sources are off in the tests (no key, {@code application.properties}).
 */
@TestConfiguration(proxyBeanMethods = false)
public class SourcingTestConfiguration {

    @Bean
    public FakeSupplierSource fakeSupplierSource() {
        return new FakeSupplierSource();
    }

    @Bean
    @Primary
    public PageFetcher fakePageFetcher() {
        return url -> Optional.empty();
    }
}
