package kz.optibuy.sourcing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import tools.jackson.databind.JsonNode;

/**
 * The search for a supplier outside the platform (D-36, {@code docs/api/10-sourcing.md}) through the real filter chain and
 * PostgreSQL, with the fake source. What is tested: the contract of the three endpoints, validation, the limit, the
 * isolation of cafes, the mark and the plan of the invitation.
 */
class SourcingApiTests extends SourcingTestSupport {

    private Cafe cafe;
    /** The category this test made, if the demo base had not made it: removed after the test (see {@link #removeOwnCategory}). */
    private UUID ownDairy;

    @BeforeEach
    void setUp() throws Exception {
        cafe = cafe("src-owner");
        ownDairy = null;
        if (count("select count(*) from category where slug = 'demo-dairy'") == 0) {
            ownDairy = insertCategory(null, "demo-dairy", "Молочная продукция", "Сүт өнімдері", 1, "[]", false);
        }
    }

    /**
     * The database is shared with the other tests. A {@code demo-dairy} left here without characteristics would be taken by
     * the demo base ({@code on conflict do nothing}), and its test would find one category too many without them.
     */
    @AfterEach
    void removeOwnCategory() {
        if (ownDairy != null) {
            jdbc.update("delete from category where id = ?", ownDairy);
        }
    }

    // ------------------------------------------------------------------------------------------ create

    @Test
    void aRequestGivesAtMostFiveCandidatesAHonestMessageAndTheProbableCategory() throws Exception {
        String query = "сливки 33 % 1 л";

        ResultActions result = create(cafe, Map.of("query", "  " + query + " ", "quantity", " 10 л ", "note", "Нужна доставка утром"));

        result.andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNotEmpty()).andExpect(jsonPath("$.query").value(query))
                .andExpect(jsonPath("$.quantity").value("10 л")).andExpect(jsonPath("$.note").value("Нужна доставка утром"))
                .andExpect(jsonPath("$.category.name").value("Молочная продукция")).andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.candidates", hasSize(lessThanOrEqualTo(5)))).andExpect(jsonPath("$.candidates[0].id").isNotEmpty())
                .andExpect(jsonPath("$.candidates[0].source").value("TWOGIS"))
                .andExpect(jsonPath("$.candidates[0].contactedChannels", empty()));
        JsonNode request = json.readTree(body(result));
        assertThat(request.path("candidates").size()).as("the fake answers with six").isEqualTo(5);
        assertThat(request.path("message").asString()).isEqualTo("""
                Здравствуйте!
                Ищем сливки 33 % 1 л.
                Нужно: 10 л.
                Нужна доставка утром
                Доставка в Алматы. Подскажите, есть ли в наличии и по какой цене?
                Нашли вас через OptiBuy.""");
        for (JsonNode candidate : request.path("candidates")) {
            assertThat(candidate.path("name").asString()).isNotBlank();
            assertThat(candidate.path("reasons").size()).isPositive();
            List<String> channels = candidate.path("contacts").valueStream().map(c -> c.path("channel").asString()).toList();
            assertThat(channels).as("contacts in the order of the contract").isSortedAccordingTo(
                    java.util.Comparator.comparingInt(List.of("WHATSAPP", "EMAIL", "TELEGRAM", "PHONE", "WEBSITE")::indexOf));
            assertThat(channels).anyMatch(channel -> !channel.equals("WEBSITE"));
        }
        // the request is in the database and belongs to this cafe
        assertThat(count("select count(*) from sourcing_request where id = ? and organization_id = ?", UUID.fromString(request.path("id").asString()), cafe.org()))
                .isEqualTo(1L);
    }

    @Test
    void theMessageAndTheCategoryAreInTheLanguageOfTheRequest() throws Exception {
        ResultActions result = cafe.owner().client().copyOfSession().withHeader("Accept-Language", "kk")
                .post(cafe.url(), Map.of("query", "сливки", "quantity", "5 л"));

        result.andExpect(status().isCreated()).andExpect(jsonPath("$.category.name").value("Сүт өнімдері"))
                .andExpect(jsonPath("$.message", startsWith("Сәлеметсіз бе!\n")))
                .andExpect(jsonPath("$.message", containsString("Қажет: 5 л.")))
                .andExpect(jsonPath("$.candidates[0].reasons[0]", containsString("2ГИС")));
        String id = json.readTree(body(result)).path("id").asString();
        // the same request read in Russian keeps its message and gives the category in Russian
        cafe.owner().client().copyOfSession().withHeader("Accept-Language", "ru").get(cafe.url() + "/" + id)
                .andExpect(status().isOk()).andExpect(jsonPath("$.category.name").value("Молочная продукция"))
                .andExpect(jsonPath("$.message", startsWith("Сәлеметсіз бе!\n")));
    }

    @Test
    void aSearchThatFindsNothingIsStill201() throws Exception {
        fake.respondWith(phrase -> List.of());

        create(cafe, Map.of("query", "сливки")).andExpect(status().isCreated()).andExpect(jsonPath("$.candidates", empty()));
    }

    @Test
    void aQueryThatIsNotFoodHasNoCategoryButIsSearchedAsTyped() throws Exception {
        create(cafe, Map.of("query", "гвозди строительные")).andExpect(status().isCreated()).andExpect(jsonPath("$.category").value((Object) null));
        assertThat(fake.queries()).containsExactly("гвозди строительные оптом");
    }

    @Test
    void withNoSourceTheAnswerIs503AndNothingIsCreated() throws Exception {
        fake.enable(false);
        long before = count("select count(*) from sourcing_request where organization_id = ?", cafe.org());

        create(cafe, Map.of("query", "сливки")).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SOURCING_UNAVAILABLE"))
                .andExpect(jsonPath("$.detail").value("Поиск поставщиков сейчас недоступен"));

        assertThat(count("select count(*) from sourcing_request where organization_id = ?", cafe.org())).isEqualTo(before);
        assertThat(fake.queries()).isEmpty();
    }

    // ------------------------------------------------------------------------------------------ validation

    @Test
    void theFieldsOfARequestAreChecked() throws Exception {
        create(cafe, Map.of("query", "а")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("query"))
                .andExpect(jsonPath("$.errors[0].message").value("Название товара: от 2 до 120 символов"));
        create(cafe, Map.of("query", "   ")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("query"));
        create(cafe, Map.of("query", "а".repeat(121))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("query"));
        create(cafe, Map.of("query", "сливки", "quantity", "1".repeat(61))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("quantity"));
        create(cafe, Map.of("query", "сливки", "note", "я".repeat(301))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("note"));
        // every wrong field is reported, and nothing is searched or counted
        create(cafe, Map.of("query", "а", "quantity", "1".repeat(61), "note", "я".repeat(301))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(3)));
        cafe.owner().client().post(cafe.url(), Map.of()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("query"));
        assertThat(fake.queries()).isEmpty();
        assertThat(count("select count(*) from sourcing_request where organization_id = ?", cafe.org())).isZero();
    }

    @Test
    void theLimitsOfTheFieldsAreAllowedAndBlankOptionalFieldsAreAbsent() throws Exception {
        create(cafe, Map.of("query", "ab", "quantity", "1".repeat(60), "note", "я".repeat(300))).andExpect(status().isCreated());
        create(cafe, Map.of("query", "а".repeat(120), "quantity", "  ", "note", "")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value((Object) null)).andExpect(jsonPath("$.note").value((Object) null));
    }

    // ------------------------------------------------------------------------------------------ limit

    @Test
    void twentyRequestsAnHourPerOrganizationThenRateLimited() throws Exception {
        for (int i = 0; i < 20; i++) {
            create(cafe, Map.of("query", "сливки " + i)).andExpect(status().isCreated());
        }

        create(cafe, Map.of("query", "сливки")).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(header().exists("Retry-After"));
        assertThat(count("select count(*) from sourcing_request where organization_id = ?", cafe.org())).isEqualTo(20L);

        // the limit is of the organization: another cafe is not affected
        Cafe other = cafe("src-other-limit");
        create(other, Map.of("query", "сливки")).andExpect(status().isCreated());
    }

    @Test
    void aStrangerCannotUseUpTheRequestsOfAnotherOrganization() throws Exception {
        TestUser stranger = registerAndLogin("src-stranger");
        for (int i = 0; i < 25; i++) {
            stranger.client().post(cafe.url(), Map.of("query", "сливки")).andExpect(status().isNotFound());
        }

        create(cafe, Map.of("query", "сливки")).andExpect(status().isCreated());
    }

    // ------------------------------------------------------------------------------------------ read

    @Test
    void aRequestIsReadBackAsItWasMade() throws Exception {
        JsonNode made = created(cafe, "сливки 33 % 1 л");

        ResultActions read = cafe.owner().client().get(cafe.url() + "/" + made.path("id").asString());

        read.andExpect(status().isOk());
        assertThat(json.readTree(body(read))).isEqualTo(made);
    }

    // ------------------------------------------------------------------------------------------ isolation of organizations

    @Test
    void anotherCafeCannotReadOrMarkTheRequestOfThisOne() throws Exception {
        JsonNode made = created(cafe, "сливки 33 % 1 л");
        String requestId = made.path("id").asString();
        String candidateId = made.path("candidates").get(0).path("id").asString();
        Cafe other = cafe("src-other");
        long notices = count("select count(*) from sourcing_notice");
        long contacted = count("select count(*) from sourcing_contacted");

        // through its own organization: the request is not in it
        other.owner().client().get(other.url() + "/" + requestId).andExpect(status().isNotFound());
        mark(other, requestId, candidateId, "WHATSAPP").andExpect(status().isNotFound());
        // through the organization of the owner: it is not a member
        other.owner().client().get(cafe.url() + "/" + requestId).andExpect(status().isNotFound());
        other.owner().client().post(cafe.url() + "/" + requestId + "/candidates/" + candidateId + "/contacts", Map.of("channel", "WHATSAPP"))
                .andExpect(status().isNotFound());
        // a missing request looks the same
        String missing = other.owner().client().get(other.url() + "/" + UUID.randomUUID()).andReturn().getResponse().getContentAsString();
        assertThat(missing).contains("\"code\":\"NOT_FOUND\"");

        assertThat(count("select count(*) from sourcing_notice")).as("nothing was marked").isEqualTo(notices);
        assertThat(count("select count(*) from sourcing_contacted")).isEqualTo(contacted);
        assertThat(jdbc.queryForObject("select contacted_channels::text from sourcing_candidate where id = ?", String.class, UUID.fromString(candidateId)))
                .isEqualTo("[]");
        // the owner still has it
        cafe.owner().client().get(cafe.url() + "/" + requestId).andExpect(status().isOk());
    }

    @Test
    void aSupplierOrganizationCannotUseTheSearch() throws Exception {
        TestUser owner = registerAndLogin("src-supplier");
        UUID supplierOrg = createOrganization(owner, "Supplier " + UUID.randomUUID(), "SUPPLIER");
        String url = "/api/organizations/" + supplierOrg + "/sourcing-requests";

        int status = owner.client().post(url, Map.of("query", "сливки")).andReturn().getResponse().getStatus();
        assertThat(status).isIn(403, 404);
        int read = owner.client().get(url + "/" + UUID.randomUUID()).andReturn().getResponse().getStatus();
        assertThat(read).isIn(403, 404);
        assertThat(count("select count(*) from sourcing_request where organization_id = ?", supplierOrg)).isZero();
    }

    @Test
    void aCandidateOfAnotherRequestOfTheSameCafeIsNotFound() throws Exception {
        JsonNode first = created(cafe, "сливки 33 % 1 л");
        JsonNode second = created(cafe, "сметана 20 %");

        mark(cafe, first.path("id").asString(), second.path("candidates").get(0).path("id").asString(), "WHATSAPP").andExpect(status().isNotFound());
        mark(cafe, first.path("id").asString(), UUID.randomUUID().toString(), "WHATSAPP").andExpect(status().isNotFound());
        mark(cafe, UUID.randomUUID().toString(), first.path("candidates").get(0).path("id").asString(), "WHATSAPP").andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------------------------------ the mark "write"

    @Test
    void aMarkIsRecordedAndRepeatingItIsNotAnError() throws Exception {
        String token = uniqueToken();
        fakeFinds(token, uniqueSupplier(token, uniqueMobile()));
        JsonNode made = created(cafe, "сливки " + token);
        String requestId = made.path("id").asString();
        String candidateId = made.path("candidates").get(0).path("id").asString();

        ResultActions first = mark(cafe, requestId, candidateId, "WHATSAPP");
        first.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(candidateId)).andExpect(jsonPath("$.contactedChannels", hasSize(1)))
                .andExpect(jsonPath("$.contactedChannels[0]").value("WHATSAPP"));
        ResultActions again = mark(cafe, requestId, candidateId, "WHATSAPP");
        again.andExpect(status().isOk());
        assertThat(json.readTree(body(again))).isEqualTo(json.readTree(body(first)));

        mark(cafe, requestId, candidateId, "EMAIL").andExpect(status().isOk()).andExpect(jsonPath("$.contactedChannels", hasSize(2)));
        cafe.owner().client().get(cafe.url() + "/" + requestId).andExpect(jsonPath("$.candidates[0].contactedChannels[0]").value("WHATSAPP"))
                .andExpect(jsonPath("$.candidates[0].contactedChannels[1]").value("EMAIL"));
        assertThat(count("select count(*) from sourcing_notice where candidate_id = ?", UUID.fromString(candidateId)))
                .as("one invitation for the candidate, not one per mark").isEqualTo(1L);
    }

    @Test
    void aCallAndAWebPageAreNotMarkedAndNeitherIsAChannelTheCandidateDoesNotHave() throws Exception {
        String token = uniqueToken();
        fakeFinds(token, uniqueSupplier(token, uniqueMobile()));
        JsonNode made = created(cafe, "сливки " + token);
        String requestId = made.path("id").asString();
        String candidateId = made.path("candidates").get(0).path("id").asString();

        for (String channel : List.of("PHONE", "WEBSITE", "TELEGRAM", "SMS", "whatsapp", "", " ")) {
            mark(cafe, requestId, candidateId, channel).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[0].field").value("channel"));
        }
        cafe.owner().client().post(cafe.url() + "/" + requestId + "/candidates/" + candidateId + "/contacts", Map.of())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("channel"));
        assertThat(count("select count(*) from sourcing_notice where candidate_id = ?", UUID.fromString(candidateId))).isZero();
        assertThat(jdbc.queryForObject("select first_contacted_at is null from sourcing_candidate where id = ?", Boolean.class, UUID.fromString(candidateId))).isTrue();
    }

    // ------------------------------------------------------------------------------------------ the invitation

    @Test
    void theFirstMarkPlansOneAnonymousInvitationAfterTheDelay() throws Exception {
        String token = uniqueToken();
        String mobile = uniqueMobile();
        fakeFinds(token, uniqueSupplier(token, mobile));
        JsonNode made = created(cafe, "сливки " + token);
        String candidateId = made.path("candidates").get(0).path("id").asString();
        assertThat(count("select count(*) from sourcing_notice where candidate_id = ?", UUID.fromString(candidateId))).as("nothing before the mark").isZero();
        long contactedBefore = count("select count(*) from sourcing_contacted");

        mark(cafe, made.path("id").asString(), candidateId, "WHATSAPP").andExpect(status().isOk());

        Map<String, Object> notice = jdbc.queryForMap("select * from sourcing_notice where candidate_id = ?", UUID.fromString(candidateId));
        assertThat(notice.get("status")).isEqualTo("PENDING");
        assertThat(notice.get("channel")).as("the candidate has an e-mail").isEqualTo("EMAIL");
        assertThat(notice.get("recipient")).isEqualTo("sales-" + token + "@example.kz");
        assertThat(notice.get("query")).isEqualTo("сливки " + token);
        assertThat(notice.get("language")).isEqualTo("ru");
        assertThat(notice.get("attempts")).isEqualTo(0);
        long minutes = jdbc.queryForObject("select extract(epoch from (send_after - created_at)) / 60 from sourcing_notice where candidate_id = ?",
                Long.class, UUID.fromString(candidateId));
        assertThat(minutes).as("PT10M").isEqualTo(10L);
        // the contact list holds the phone and the e-mail as HMACs (the derived WhatsApp is the same contact as the phone)
        assertThat(count("select count(*) from sourcing_contacted")).isEqualTo(contactedBefore + 2);
        assertThat(jdbc.queryForObject("select count(*) from sourcing_contacted where octet_length(contact_hash) = 32", Long.class))
                .isEqualTo(count("select count(*) from sourcing_contacted"));
        assertThat(mobile).startsWith("+7701");
    }

    @Test
    void aCandidateWithOnlyAMobilePhoneIsInvitedOverWhatsApp() throws Exception {
        String token = uniqueToken();
        fakeFinds(token, List.of(FakeSupplierSource.entry("Сливки Опт " + token, List.of("Молочная продукция"),
                FakeSupplierSource.phone(uniqueMobile()))));
        JsonNode made = created(cafe, "сливки " + token);
        String candidateId = made.path("candidates").get(0).path("id").asString();
        String whatsapp = made.path("candidates").get(0).path("contacts").get(0).path("value").asString();
        assertThat(made.path("candidates").get(0).path("contacts").get(0).path("derived").asBoolean()).isTrue();

        mark(cafe, made.path("id").asString(), candidateId, "WHATSAPP").andExpect(status().isOk());

        Map<String, Object> notice = jdbc.queryForMap("select * from sourcing_notice where candidate_id = ?", UUID.fromString(candidateId));
        assertThat(notice.get("channel")).isEqualTo("WHATSAPP");
        assertThat(notice.get("recipient")).isEqualTo(whatsapp);
    }

    @Test
    void aSupplierWhomAnotherCafeWroteToIsNotInvitedAgain() throws Exception {
        String token = uniqueToken();
        fakeFinds(token, uniqueSupplier(token, uniqueMobile()));
        Cafe second = cafe("src-second");
        JsonNode firstRequest = created(cafe, "сливки " + token);
        JsonNode secondRequest = created(second, "сливки " + token);
        String firstCandidate = firstRequest.path("candidates").get(0).path("id").asString();
        String secondCandidate = secondRequest.path("candidates").get(0).path("id").asString();
        assertThat(firstCandidate).isNotEqualTo(secondCandidate);

        mark(cafe, firstRequest.path("id").asString(), firstCandidate, "EMAIL").andExpect(status().isOk());
        mark(second, secondRequest.path("id").asString(), secondCandidate, "EMAIL").andExpect(status().isOk())
                .andExpect(jsonPath("$.contactedChannels[0]").value("EMAIL"));

        assertThat(count("select count(*) from sourcing_notice where query = ?", "сливки " + token)).as("one invitation for the supplier").isEqualTo(1L);
        // the same cafe on another request of the same supplier is not invited either
        JsonNode third = created(cafe, "сливки " + token);
        mark(cafe, third.path("id").asString(), third.path("candidates").get(0).path("id").asString(), "WHATSAPP").andExpect(status().isOk());
        assertThat(count("select count(*) from sourcing_notice where query = ?", "сливки " + token)).isEqualTo(1L);
    }

    @Test
    void twoCafesPressingAtTheSameMomentLeaveOneInvitation() throws Exception {
        String token = uniqueToken();
        fakeFinds(token, uniqueSupplier(token, uniqueMobile()));
        Cafe second = cafe("src-race");
        JsonNode firstRequest = created(cafe, "сливки " + token);
        JsonNode secondRequest = created(second, "сливки " + token);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<Integer> a = pool.submit(() -> {
                go.await();
                return mark(cafe, firstRequest.path("id").asString(), firstRequest.path("candidates").get(0).path("id").asString(), "EMAIL")
                        .andReturn().getResponse().getStatus();
            });
            java.util.concurrent.Future<Integer> b = pool.submit(() -> {
                go.await();
                return mark(second, secondRequest.path("id").asString(), secondRequest.path("candidates").get(0).path("id").asString(), "EMAIL")
                        .andReturn().getResponse().getStatus();
            });
            go.countDown();

            assertThat(a.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(b.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }

        assertThat(count("select count(*) from sourcing_notice where query = ?", "сливки " + token)).isEqualTo(1L);
    }

    @Test
    void aFailedMarkLeavesNoInvitationAndNoListedContact() throws Exception {
        String token = uniqueToken();
        fakeFinds(token, uniqueSupplier(token, uniqueMobile()));
        JsonNode made = created(cafe, "сливки " + token);
        long before = count("select count(*) from sourcing_contacted");

        mark(cafe, made.path("id").asString(), made.path("candidates").get(0).path("id").asString(), "PHONE").andExpect(status().isBadRequest());

        assertThat(count("select count(*) from sourcing_contacted")).isEqualTo(before);
        assertThat(count("select count(*) from sourcing_notice where query = ?", "сливки " + token)).isZero();
    }
}
