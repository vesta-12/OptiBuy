package kz.optibuy.shared.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.data.core.TypeInformation;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.shared.i18n.LocalizationConfig;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The error format on its own, without the application context (so that every branch is cheap to reach). */
class ApiExceptionHandlerTests {

    private final MockMvc mvc = buildMockMvc();

    @Test
    void apiExceptionKeepsItsStatusAndCode() throws Exception {
        mvc.perform(get("/fail/conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("SOME_CONFLICT"))
                .andExpect(jsonPath("$.detail").value("Не удалось выполнить запрос"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.instance").value("/fail/conflict"));
        mvc.perform(get("/fail/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get("/fail/denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void problemJsonEvenWhenTheClientAcceptsOnlyPlainJson() throws Exception {
        mvc.perform(get("/fail/conflict").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void unexpectedExceptionIsAGenericServerErrorWithoutDetails() throws Exception {
        mvc.perform(get("/fail/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("Внутренняя ошибка сервера"))
                .andExpect(content().string(not(containsString("select"))))
                .andExpect(content().string(not(containsString("IllegalState"))))
                .andExpect(content().string(not(containsString("stackTrace"))))
                .andExpect(content().string(not(containsString("at kz."))));
    }

    @Test
    void unknownSortPropertyFromTheRepositoryIsABadRequest() throws Exception {
        mvc.perform(get("/fail/sort"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"))
                .andExpect(jsonPath("$.detail").value("Сортировка по полю «secret» не поддерживается"))
                .andExpect(content().string(not(containsString("String"))));
    }

    @Test
    void databaseErrorsDoNotLeakSqlOrValues() throws Exception {
        mvc.perform(get("/fail/integrity"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(content().string(not(containsString("insert"))))
                .andExpect(content().string(not(containsString("alice@example.com"))));
    }

    @Test
    void optimisticLockFailureIsAConflict() throws Exception {
        mvc.perform(get("/fail/optimistic"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    void bodyValidationListsFieldErrorsInAStableOrder() throws Exception {
        mvc.perform(post("/items").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\",\"code\":\"toolong\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[0].field").value("code"))
                .andExpect(jsonPath("$.errors[1].field").value("name"));
    }

    @Test
    void malformedBodyDoesNotEchoTheParserMessage() throws Exception {
        mvc.perform(post("/items").contentType(MediaType.APPLICATION_JSON).content("{\"name\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(content().string(not(containsString("Unexpected"))));
    }

    @Test
    void typeMismatchAndMissingParameterAreValidationFailures() throws Exception {
        mvc.perform(get("/items/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("id"));
        mvc.perform(get("/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("q"))
                .andExpect(jsonPath("$.errors[0].message").value("Обязательный параметр"));
    }

    @Test
    void springMvcErrorsGetAStableCode() throws Exception {
        mvc.perform(get("/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(post("/search"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        mvc.perform(post("/items").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    /** Something other than ApiException asked for a 429. It must not read as BAD_REQUEST. */
    @Test
    void aFrameworkTooManyRequestsGetsItsCode() throws Exception {
        mvc.perform(get("/fail/framework-429"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    private static MockMvc buildMockMvc() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        return MockMvcBuilders.standaloneSetup(new FaultyController())
                .setControllerAdvice(new ApiExceptionHandler(new ApiMessages(LocalizationConfig.messageSource())))
                .setValidator(validator)
                .build();
    }

    record Item(@NotBlank String name, @Size(max = 3) String code) {
    }

    @RestController
    static class FaultyController {

        @GetMapping("/fail/conflict")
        void conflict() {
            throw ApiException.conflict("SOME_CONFLICT", "Something clashes");
        }

        @GetMapping("/fail/not-found")
        void notFound() {
            throw ApiException.notFound("No such thing");
        }

        @GetMapping("/fail/denied")
        void denied() {
            throw new AccessDeniedException("internal reason");
        }

        @GetMapping("/fail/framework-429")
        void framework429() {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        }

        @GetMapping("/fail/boom")
        void boom() {
            throw new IllegalStateException("select * from user_account where password_hash = 'x'");
        }

        @GetMapping("/fail/sort")
        void sort() {
            throw new PropertyReferenceException("secret", TypeInformation.of(String.class), List.of());
        }

        @GetMapping("/fail/integrity")
        void integrity() {
            throw new DataIntegrityViolationException(
                    "insert into user_account values ('alice@example.com') violates unique constraint");
        }

        @GetMapping("/fail/optimistic")
        void optimistic() {
            throw new OptimisticLockingFailureException("row was updated by another transaction");
        }

        @PostMapping("/items")
        void create(@Valid @RequestBody Item item) {
        }

        @GetMapping("/items/{id}")
        void get(@PathVariable UUID id) {
        }

        @GetMapping("/search")
        void search(@RequestParam String q) {
        }
    }
}
