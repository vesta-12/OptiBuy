package kz.optibuy.sourcing.service;

import java.time.Clock;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

import kz.optibuy.catalog.VerifiedProductNames;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.shared.logging.LogContext;
import kz.optibuy.shared.outbound.OutboundMessages;
import kz.optibuy.sourcing.persistence.SourcingStore;
import kz.optibuy.sourcing.service.match.CategoryClassifier;
import kz.optibuy.sourcing.service.match.Lexicon;
import kz.optibuy.sourcing.service.source.ExternalHttp;
import kz.optibuy.sourcing.service.source.JdkExternalHttp;
import kz.optibuy.sourcing.service.source.PageFetcher;
import kz.optibuy.sourcing.service.source.PageTransport;
import kz.optibuy.sourcing.service.source.SafePageFetcher;
import kz.optibuy.sourcing.service.source.SupplierSource;
import kz.optibuy.sourcing.service.source.SupplierSearch;
import kz.optibuy.sourcing.service.source.TwoGisSource;
import kz.optibuy.sourcing.service.source.UrlGuard;
import kz.optibuy.sourcing.service.source.WebSearchSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wiring of the module (D-36). The sources are beans that are off without a key; the search asks every {@link SupplierSource}
 * bean, so a test adds a fake one. The background jobs are off in the tests: the shared context stays alive between test
 * classes, and a sender in the background would change the database under the route checks.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SourcingProperties.class)
class SourcingConfig {

    @Bean
    ExternalHttp sourcingHttp() {
        return new JdkExternalHttp();
    }

    @Bean
    Lexicon sourcingLexicon() {
        return Lexicon.load();
    }

    @Bean
    TwoGisSource twoGisSource(ExternalHttp http, JsonMapper json, SourcingProperties properties) {
        SourcingProperties.TwoGis settings = properties.twogis();
        return new TwoGisSource(http, json, settings.apiKey(), settings.regionId(), settings.baseUrl());
    }

    @Bean
    WebSearchSource webSearchSource(ExternalHttp http, JsonMapper json, SourcingProperties properties) {
        return new WebSearchSource(http, json, properties.web().parsed(), properties.web().apiKey());
    }

    /** The guard and the socket that connects to the address the guard chose. */
    @Bean
    PageFetcher sourcingPageFetcher() {
        return new SafePageFetcher(new UrlGuard(), new PageTransport.Sockets());
    }

    @Bean
    SupplierSearch supplierSearch(List<SupplierSource> sources, PageFetcher pages, SourcingProperties properties) {
        return new SupplierSearch(sources, pages, properties.searchTimeout());
    }

    @Bean
    CategoryClassifier categoryClassifier(Lexicon lexicon, VerifiedProductNames products, CategoryDirectory categories) {
        return new CategoryClassifier(lexicon, products, categories);
    }

    @Bean
    WhatsAppSender whatsAppSender(ExternalHttp http, JsonMapper json, SourcingProperties properties) {
        return new WhatsAppCloudClient(http, json, properties.notice().whatsapp());
    }

    @Bean
    NoticeProcessor noticeProcessor(SourcingStore store, OutboundMessages outbound, WhatsAppSender whatsapp, SourcingMessages texts,
            SourcingProperties properties, PlatformTransactionManager transactionManager) {
        return new NoticeProcessor(store, outbound, whatsapp, texts, properties, transactionManager, Clock.systemUTC());
    }

    @Bean
    SourcingCleanup sourcingCleanup(SourcingStore store, SourcingProperties properties) {
        return new SourcingCleanup(store, properties, Clock.systemUTC());
    }

    /** Invitations that are due, every {@code optibuy.sourcing.worker.interval} (a minute). */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnBooleanProperty(name = "optibuy.sourcing.worker.enabled", matchIfMissing = true)
    static class Worker {

        private final NoticeProcessor processor;

        Worker(NoticeProcessor processor) {
            this.processor = processor;
        }

        @Scheduled(fixedDelayString = "${optibuy.sourcing.worker.interval:PT1M}", initialDelayString = "${optibuy.sourcing.worker.interval:PT1M}")
        void run() {
            try (LogContext.Scope ignored = LogContext.job("sourcing-notices")) {
                processor.processDue();
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnBooleanProperty(name = "optibuy.sourcing.cleanup.enabled", matchIfMissing = true)
    static class Cleanup {

        private final SourcingCleanup cleanup;

        Cleanup(SourcingCleanup cleanup) {
            this.cleanup = cleanup;
        }

        @Scheduled(fixedDelayString = "${optibuy.sourcing.cleanup.interval:PT6H}", initialDelayString = "${optibuy.sourcing.cleanup.interval:PT6H}")
        void run() {
            try (LogContext.Scope ignored = LogContext.job("sourcing-cleanup")) {
                cleanup.run();
            }
        }
    }

    /** The classifier is rebuilt every hour from the lexicon and the verified products of the catalog. */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnBooleanProperty(name = "optibuy.sourcing.classifier.retrain-enabled", matchIfMissing = true)
    static class Retrain {

        private final CategoryClassifier classifier;

        Retrain(CategoryClassifier classifier) {
            this.classifier = classifier;
        }

        @Scheduled(fixedDelayString = "${optibuy.sourcing.classifier.retrain-interval:PT1H}",
                initialDelayString = "${optibuy.sourcing.classifier.retrain-interval:PT1H}")
        void run() {
            try (LogContext.Scope ignored = LogContext.job("sourcing-classifier")) {
                classifier.retrain();
            }
        }
    }
}
