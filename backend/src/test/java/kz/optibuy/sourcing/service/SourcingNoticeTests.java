package kz.optibuy.sourcing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

import kz.optibuy.shared.outbound.Channel;
import kz.optibuy.shared.outbound.ChannelDisabledException;
import kz.optibuy.shared.outbound.OutboundMessage;
import kz.optibuy.shared.outbound.OutboundMessages;
import kz.optibuy.sourcing.FakeSupplierSource;
import kz.optibuy.sourcing.SourcingTestSupport;
import kz.optibuy.sourcing.persistence.SourcingStore;
import kz.optibuy.sourcing.service.source.ExternalHttp;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The anonymous invitation of D-36: what the processor does with a planned notice, which text goes out (nothing about the
 * cafe), what happens when a channel is off, and the retention.
 */
class SourcingNoticeTests extends SourcingTestSupport {

    private static final String URL = "https://optibuy.test/register?type=supplier";

    @Autowired
    private SourcingStore store;
    @Autowired
    private SourcingMessages texts;
    @Autowired
    private SourcingProperties properties;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private NoticeProcessor realProcessor;
    @Autowired
    private SourcingCleanup cleanup;

    private final Instant later = Instant.now().plus(Duration.ofMinutes(11));

    /** The id of the notice and the e-mail or phone of the supplier it is for. */
    private record Planned(UUID noticeId, UUID candidateId, String cafeName, String query) {
    }

    @BeforeEach
    void noOtherNotices() {
        jdbc.update("delete from sourcing_notice");
    }

    private NoticeProcessor processor(OutboundMessages outbound, WhatsAppSender whatsapp, SourcingProperties settings) {
        return new NoticeProcessor(store, outbound, whatsapp, texts, settings, transactions, Clock.systemUTC());
    }

    private static WhatsAppSender whatsapp(boolean enabled, WhatsAppSender.Result result, List<List<String>> calls) {
        return new WhatsAppSender() {
            @Override
            public boolean enabled() {
                return enabled;
            }

            @Override
            public Result send(String to, String language, String query, String registerUrl) {
                calls.add(List.of(to, language, query, registerUrl));
                return result;
            }
        };
    }

    private OutboundMessages mailOn() {
        OutboundMessages outbound = mock(OutboundMessages.class);
        when(outbound.enabled(Channel.EMAIL)).thenReturn(true);
        return outbound;
    }

    /** A request of a new cafe with one supplier, marked "write": a notice is planned. */
    private Planned planned(boolean withEmail, String language) throws Exception {
        Cafe cafe = cafe("notice");
        String token = uniqueToken();
        String mobile = uniqueMobile();
        fakeFinds(token, List.of(withEmail
                ? FakeSupplierSource.entry("Сливки Опт " + token, List.of("Молочная продукция"), FakeSupplierSource.phone(mobile),
                        FakeSupplierSource.email("sales-" + token + "@example.kz"))
                : FakeSupplierSource.entry("Сливки Опт " + token, List.of("Молочная продукция"), FakeSupplierSource.phone(mobile))));
        String query = "сливки " + token;
        JsonNode made = json.readTree(body(cafe.owner().client().copyOfSession().withHeader("Accept-Language", language)
                .post(cafe.url(), Map.of("query", query, "quantity", "Q-" + token, "note", "N-" + token))));
        UUID candidate = UUID.fromString(made.path("candidates").get(0).path("id").asString());
        mark(cafe, made.path("id").asString(), candidate.toString(), "WHATSAPP");
        UUID notice = jdbc.queryForObject("select id from sourcing_notice where candidate_id = ?", UUID.class, candidate);
        String cafeName = jdbc.queryForObject("select name from organization where id = ?", String.class, cafe.org());
        return new Planned(notice, candidate, cafeName, query);
    }

    private Map<String, Object> notice(Planned planned) {
        return jdbc.queryForMap("select * from sourcing_notice where id = ?", planned.noticeId());
    }

    // ------------------------------------------------------------------------------------------ e-mail

    @Test
    void anEmailInvitationIsQueuedWithTheTextOfTheContractAndNothingAboutTheCafe() throws Exception {
        Planned planned = planned(true, "ru");
        OutboundMessages outbound = mailOn();

        int handled = processor(outbound, whatsapp(false, WhatsAppSender.Result.SENT, new ArrayList<>()), properties).processDue(later);

        assertThat(handled).isEqualTo(1);
        ArgumentCaptor<OutboundMessage> sent = ArgumentCaptor.forClass(OutboundMessage.class);
        verify(outbound, times(1)).enqueue(sent.capture());
        OutboundMessage message = sent.getValue();
        assertThat(message.channel()).isEqualTo(Channel.EMAIL);
        assertThat(message.recipient()).isEqualTo("sales-" + planned.query().substring("сливки ".length()) + "@example.kz");
        assertThat(message.subject()).isEqualTo("Вашу компанию нашли на OptiBuy");
        assertThat(message.language()).isEqualTo(Locale.of("ru"));
        assertThat(message.category()).isEqualTo("sourcing.invitation");
        assertThat(message.body()).isEqualTo("Здравствуйте! Недавно на платформе OptiBuy искали «" + planned.query() + "». Наша система нашла вашу "
                + "компанию, и пользователь решил вам написать. Если хотите, чтобы заведения находили вас проще и сразу видели ваши товары, "
                + "зарегистрируйтесь на OptiBuy — это бесплатно: " + URL + ". Это единственное сообщение, больше писать не будем.");
        String token = planned.query().substring("сливки ".length());
        assertThat(message.body() + message.subject()).doesNotContain(planned.cafeName()).doesNotContain("Q-" + token).doesNotContain("N-" + token)
                .doesNotContain("Cafe");
        Map<String, Object> row = notice(planned);
        assertThat(row.get("status")).isEqualTo("QUEUED");
        assertThat(row.get("recipient")).as("erased when finished").isNull();
        assertThat(row.get("finished_at")).isNotNull();

        // handled once: nothing is left to take
        assertThat(processor(outbound, whatsapp(false, WhatsAppSender.Result.SENT, new ArrayList<>()), properties).processDue(later.plus(Duration.ofDays(1))))
                .isZero();
        verify(outbound, times(1)).enqueue(any());
    }

    @Test
    void aKazakhRequestInvitesInKazakh() throws Exception {
        Planned planned = planned(true, "kk");
        OutboundMessages outbound = mailOn();

        processor(outbound, whatsapp(false, WhatsAppSender.Result.SENT, new ArrayList<>()), properties).processDue(later);

        ArgumentCaptor<OutboundMessage> sent = ArgumentCaptor.forClass(OutboundMessage.class);
        verify(outbound).enqueue(sent.capture());
        assertThat(sent.getValue().language()).isEqualTo(Locale.of("kk"));
        assertThat(sent.getValue().body()).startsWith("Сәлеметсіз бе! Жуырда OptiBuy платформасында «" + planned.query() + "» іздеді.").contains(URL)
                .endsWith("Бұл жалғыз хабарлама, енді жазбаймыз.");
        assertThat(sent.getValue().subject()).isEqualTo("Сіздің компанияңызды OptiBuy-да таптық");
    }

    @Test
    void nothingIsSentBeforeTheDelayHasPassed() throws Exception {
        Planned planned = planned(true, "ru");
        OutboundMessages outbound = mailOn();

        assertThat(processor(outbound, whatsapp(false, WhatsAppSender.Result.SENT, new ArrayList<>()), properties).processDue(Instant.now().plus(Duration.ofMinutes(9))))
                .isZero();

        verify(outbound, never()).enqueue(any());
        assertThat(notice(planned).get("status")).isEqualTo("PENDING");
    }

    @Test
    void withMailSwitchedOffTheNoticeHasNoChannelAndNothingIsSent() throws Exception {
        Planned planned = planned(true, "ru");
        OutboundMessages outbound = mock(OutboundMessages.class);
        when(outbound.enabled(Channel.EMAIL)).thenReturn(false);

        processor(outbound, whatsapp(true, WhatsAppSender.Result.SENT, new ArrayList<>()), properties).processDue(later);

        verify(outbound, never()).enqueue(any());
        assertThat(notice(planned).get("status")).isEqualTo("NO_CHANNEL");
        assertThat(notice(planned).get("recipient")).isNull();
    }

    @Test
    void theRealProcessorWithTheMailOffOfTheTestsAnswersNoChannel() throws Exception {
        Planned planned = planned(true, "ru");

        assertThat(realProcessor.processDue(later)).isEqualTo(1);

        assertThat(notice(planned).get("status")).isEqualTo("NO_CHANNEL");
    }

    @Test
    void aChannelSwitchedOffInTheMomentOfQueueingIsNoChannelToo() throws Exception {
        Planned planned = planned(true, "ru");
        OutboundMessages outbound = mailOn();
        doThrow(new ChannelDisabledException(Channel.EMAIL)).when(outbound).enqueue(any());

        processor(outbound, whatsapp(false, WhatsAppSender.Result.SENT, new ArrayList<>()), properties).processDue(later);

        assertThat(notice(planned).get("status")).isEqualTo("NO_CHANNEL");
    }

    @Test
    void withoutARegistrationLinkNothingIsSent() throws Exception {
        Planned planned = planned(true, "ru");
        OutboundMessages outbound = mailOn();
        SourcingProperties noLink = new SourcingProperties(properties.twogis(), properties.web(), properties.contactSecret(), "",
                properties.noticeDelay(), properties.searchTimeout(), properties.retention(), properties.notice(), properties.worker(),
                properties.cleanup(), properties.classifier());

        processor(outbound, whatsapp(true, WhatsAppSender.Result.SENT, new ArrayList<>()), noLink).processDue(later);

        verify(outbound, never()).enqueue(any());
        assertThat(notice(planned).get("status")).isEqualTo("NO_CHANNEL");
    }

    // ------------------------------------------------------------------------------------------ WhatsApp

    @Test
    void aSupplierWithoutEmailIsInvitedOverWhatsApp() throws Exception {
        Planned planned = planned(false, "ru");
        List<List<String>> calls = new ArrayList<>();
        OutboundMessages outbound = mailOn();
        String recipient = (String) notice(planned).get("recipient");
        assertThat(notice(planned).get("channel")).isEqualTo("WHATSAPP");

        processor(outbound, whatsapp(true, WhatsAppSender.Result.SENT, calls), properties).processDue(later);

        assertThat(calls).containsExactly(List.of(recipient, "ru", planned.query(), URL));
        verify(outbound, never()).enqueue(any());
        assertThat(notice(planned).get("status")).isEqualTo("SENT");
        assertThat(notice(planned).get("recipient")).isNull();
    }

    @Test
    void whatsAppThatIsNotConfiguredIsNoChannel() throws Exception {
        Planned planned = planned(false, "ru");
        List<List<String>> calls = new ArrayList<>();

        processor(mailOn(), whatsapp(false, WhatsAppSender.Result.SENT, calls), properties).processDue(later);

        assertThat(calls).isEmpty();
        assertThat(notice(planned).get("status")).isEqualTo("NO_CHANNEL");
    }

    @Test
    void aRefusalForGoodIsFailedAndATemporaryOneIsTriedAgainThreeTimes() throws Exception {
        Planned refused = planned(false, "ru");
        processor(mailOn(), whatsapp(true, WhatsAppSender.Result.REJECTED, new ArrayList<>()), properties).processDue(later);
        assertThat(notice(refused).get("status")).isEqualTo("FAILED");

        Planned busy = planned(false, "ru");
        List<List<String>> calls = new ArrayList<>();
        NoticeProcessor temporary = processor(mailOn(), whatsapp(true, WhatsAppSender.Result.TEMPORARY_FAILURE, calls), properties);
        temporary.processDue(later);
        assertThat(notice(busy)).containsEntry("status", "PENDING").containsEntry("attempts", 1);
        assertThat(notice(busy).get("recipient")).as("still needed").isNotNull();
        assertThat(temporary.processDue(later.plus(Duration.ofMinutes(1)))).as("not before the pause").isZero();
        temporary.processDue(later.plus(Duration.ofHours(1)));
        assertThat(notice(busy)).containsEntry("status", "PENDING").containsEntry("attempts", 2);
        temporary.processDue(later.plus(Duration.ofHours(2)));
        assertThat(notice(busy)).containsEntry("status", "FAILED").containsEntry("attempts", 3);
        assertThat(notice(busy).get("recipient")).isNull();
        assertThat(calls).hasSize(3);
    }

    @Test
    void aNoticeThatWasTakenIsNotTakenAgainWhileItIsBeingSent() throws Exception {
        Planned planned = planned(false, "ru");

        List<SourcingStore.NoticeRow> first = store.claimDueNotices(later, 10, Duration.ofMinutes(10));
        List<SourcingStore.NoticeRow> second = store.claimDueNotices(later.plusSeconds(5), 10, Duration.ofMinutes(10));

        assertThat(first).extracting(SourcingStore.NoticeRow::id).containsExactly(planned.noticeId());
        assertThat(second).isEmpty();
    }

    // ------------------------------------------------------------------------------------------ the WhatsApp Cloud API

    private static final class RecordingHttp implements ExternalHttp {
        String url;
        Map<String, String> headers;
        String body;
        IOExceptionOr result = IOExceptionOr.ok();

        record IOExceptionOr(int status, boolean fail) {
            static IOExceptionOr ok() {
                return new IOExceptionOr(200, false);
            }
        }

        @Override
        public String get(String url, Map<String, String> headers, Duration timeout) {
            throw new AssertionError("not used");
        }

        @Override
        public String postJson(String url, Map<String, String> headers, String json, Duration timeout) throws java.io.IOException {
            this.url = url;
            this.headers = headers;
            this.body = json;
            if (result.fail()) {
                throw new java.io.IOException("down");
            }
            if (result.status() / 100 != 2) {
                throw new StatusException(result.status());
            }
            return "{}";
        }
    }

    @Test
    void theCloudApiGetsATemplateMessageWithTheBearerToken() throws Exception {
        RecordingHttp http = new RecordingHttp();
        SourcingProperties.WhatsApp settings = new SourcingProperties.WhatsApp("tok-123", "1099", "supplier_invite", "v21.0", "https://graph.facebook.com");
        WhatsAppCloudClient client = new WhatsAppCloudClient(http, JsonMapper.builder().build(), settings);

        assertThat(client.enabled()).isTrue();
        assertThat(client.send("+77011234567", "kk", "сливки\n 33 %", URL)).isEqualTo(WhatsAppSender.Result.SENT);

        assertThat(http.url).isEqualTo("https://graph.facebook.com/v21.0/1099/messages");
        assertThat(http.headers).containsEntry("Authorization", "Bearer tok-123");
        JsonNode body = JsonMapper.builder().build().readTree(http.body);
        assertThat(body.path("messaging_product").asString()).isEqualTo("whatsapp");
        assertThat(body.path("to").asString()).isEqualTo("77011234567");
        assertThat(body.path("type").asString()).isEqualTo("template");
        assertThat(body.path("template").path("name").asString()).isEqualTo("supplier_invite");
        assertThat(body.path("template").path("language").path("code").asString()).isEqualTo("kk");
        JsonNode parameters = body.path("template").path("components").get(0).path("parameters");
        assertThat(parameters.get(0).path("text").asString()).as("no line breaks in a template parameter").isEqualTo("сливки 33 %");
        assertThat(parameters.get(1).path("text").asString()).isEqualTo(URL);
        assertThat(http.body).doesNotContain("tok-123");
    }

    @Test
    void theCloudApiAnswersAreTurnedIntoResults() {
        SourcingProperties.WhatsApp settings = new SourcingProperties.WhatsApp("tok", "1", "t", null, null);
        RecordingHttp http = new RecordingHttp();
        WhatsAppCloudClient client = new WhatsAppCloudClient(http, JsonMapper.builder().build(), settings);

        http.result = new RecordingHttp.IOExceptionOr(400, false);
        assertThat(client.send("+77011234567", "ru", "q", URL)).isEqualTo(WhatsAppSender.Result.REJECTED);
        http.result = new RecordingHttp.IOExceptionOr(429, false);
        assertThat(client.send("+77011234567", "ru", "q", URL)).isEqualTo(WhatsAppSender.Result.TEMPORARY_FAILURE);
        http.result = new RecordingHttp.IOExceptionOr(503, false);
        assertThat(client.send("+77011234567", "ru", "q", URL)).isEqualTo(WhatsAppSender.Result.TEMPORARY_FAILURE);
        http.result = new RecordingHttp.IOExceptionOr(0, true);
        assertThat(client.send("+77011234567", "ru", "q", URL)).isEqualTo(WhatsAppSender.Result.TEMPORARY_FAILURE);
    }

    @Test
    void whatsAppIsOffUnlessTheTokenTheNumberAndTheTemplateAreAllSet() {
        assertThat(new SourcingProperties.WhatsApp("", "1", "t", null, null).enabled()).isFalse();
        assertThat(new SourcingProperties.WhatsApp("tok", "", "t", null, null).enabled()).isFalse();
        assertThat(new SourcingProperties.WhatsApp("tok", "1", "", null, null).enabled()).isFalse();
        assertThat(new SourcingProperties.WhatsApp("tok", "1", "t", null, null).enabled()).isTrue();
        assertThat(properties.notice().whatsapp().enabled()).as("off in the tests").isFalse();
    }

    // ------------------------------------------------------------------------------------------ retention

    @Test
    void oldRequestsAndFinishedNoticesAreDeletedButTheListOfInvitedContactsStays() throws Exception {
        Planned old = planned(true, "ru");
        Planned young = planned(true, "ru");
        UUID oldRequest = jdbc.queryForObject("select request_id from sourcing_candidate where id = ?", UUID.class, old.candidateId());
        UUID youngRequest = jdbc.queryForObject("select request_id from sourcing_candidate where id = ?", UUID.class, young.candidateId());
        jdbc.update("update sourcing_request set created_at = ? where id = ?", Timestamp.from(Instant.now().minus(Duration.ofDays(31))), oldRequest);
        processor(mailOn(), whatsapp(false, WhatsAppSender.Result.SENT, new ArrayList<>()), properties).processDue(later);
        jdbc.update("update sourcing_notice set finished_at = ? where id = ?", Timestamp.from(Instant.now().minus(Duration.ofDays(31))), old.noticeId());
        Planned waiting = planned(true, "ru");
        long contacted = count("select count(*) from sourcing_contacted");

        cleanup.run();

        assertThat(count("select count(*) from sourcing_request where id = ?", oldRequest)).isZero();
        assertThat(count("select count(*) from sourcing_candidate where id = ?", old.candidateId())).isZero();
        assertThat(count("select count(*) from sourcing_request where id = ?", youngRequest)).isEqualTo(1L);
        assertThat(count("select count(*) from sourcing_notice where id = ?", old.noticeId())).as("finished and old").isZero();
        assertThat(count("select count(*) from sourcing_notice where id = ?", young.noticeId())).as("finished a moment ago").isEqualTo(1L);
        assertThat(count("select count(*) from sourcing_notice where id = ?", waiting.noticeId())).as("still waiting").isEqualTo(1L);
        assertThat(count("select count(*) from sourcing_contacted")).as("never deleted").isEqualTo(contacted);
    }
}
