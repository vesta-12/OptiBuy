package kz.optibuy.routes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.stereotype.Controller;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.handler.BeanNameUrlHandlerMapping;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import kz.optibuy.IntegrationTestSupport;

/** The check that fails the build when a new route is not in the registry. */
class RouteRegistryCoverageTests extends IntegrationTestSupport {

    private static final String[] SECURITY_FILTERS = {
        "DisableEncodeUrlFilter", "WebAsyncManagerIntegrationFilter", "SecurityContextHolderFilter", "HeaderWriterFilter",
        "CorsFilter", "CsrfFilter", "LogoutFilter", "RequestCacheAwareFilter", "SecurityContextHolderAwareRequestFilter",
        "AnonymousAuthenticationFilter", "SessionManagementFilter", "ExceptionTranslationFilter", "AuthorizationFilter",
        // B0-10: puts user.id into the log fields; it never answers by itself
        "UserLogFilter"};

    @Autowired
    ApplicationContext context;

    private RouteCoverage.Discovery discovered() {
        return RouteCoverage.discover(context.getBeansOfType(RequestMappingHandlerMapping.class).values());
    }

    @Test
    void everyRouteOfTheApplicationIsInTheRegistryAndTheOtherWayRound() {
        assertThat(RouteCoverage.problems(discovered(), RouteRegistry.ALL)).isEmpty();
    }

    /** The comparison would be empty and green if discovery found nothing. A few are enough: the registry lists the rest. */
    @Test
    void discoveryReallySeesTheApplication() {
        assertThat(discovered().routes()).extracting(RouteKey::toString).contains("GET /api/auth/me",
                "PATCH /api/organizations/{organizationId}", "DELETE /api/organizations/{organizationId}/members/{membershipId}");
    }

    /** A route in a RouterFunction, or a bean named like a path, would not be in RequestMappingHandlerMapping. */
    @Test
    void noRoutesAreDefinedAnotherWay() {
        assertThat(context.getBeansOfType(RouterFunction.class)).isEmpty();
        assertThat(context.getBeansOfType(HandlerMapping.class).keySet()).containsExactlyInAnyOrder(
                "requestMappingHandlerMapping", "beanNameHandlerMapping", "routerFunctionMapping", "resourceHandlerMapping",
                "welcomePageHandlerMapping", "welcomePageNotAcceptableHandlerMapping", "healthEndpointWebMvcHandlerMapping");
        assertThat(context.getBean(BeanNameUrlHandlerMapping.class).getHandlerMap()).isEmpty();
        assertThat(context.getBean("resourceHandlerMapping", SimpleUrlHandlerMapping.class).getHandlerMap().keySet())
                .noneMatch(path -> path.startsWith("/api"));
        // the handler of /** would also serve a file from here, behind nothing but the login
        for (String folder : List.of("static", "public", "resources", "META-INF/resources")) {
            assertThat(new ClassPathResource(folder + "/api").exists()).as(folder).isFalse();
        }
    }

    /** A filter added inside the security chain is not registered with the server, and it could answer by itself. */
    @Test
    void noRoutesHideInTheSecurityFilters() {
        Set<String> filters = context.getBean(FilterChainProxy.class).getFilterChains().stream()
                .flatMap(chain -> chain.getFilters().stream()).map(filter -> filter.getClass().getSimpleName())
                .collect(Collectors.toSet());

        assertThat(filters).containsExactlyInAnyOrder(SECURITY_FILTERS);
    }

    /** A controller present in production but not here would not be compared with anything. */
    @Test
    void everyControllerOfTheApplicationIsInThisContext() {
        List<JavaClass> controllers = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("kz.optibuy").stream()
                .filter(javaClass -> javaClass.isMetaAnnotatedWith(Controller.class) || javaClass.isAnnotatedWith(Controller.class)).toList();

        assertThat(controllers).extracting(JavaClass::getSimpleName).contains("AuthController", "OrganizationController", "MemberController");
        for (JavaClass controller : controllers) {
            assertThat(context.getBeanNamesForType(controller.reflect())).as(controller.getName()).hasSize(1);
        }
    }

    /** The one route left out of the registry, so it must not be a way in. */
    @Test
    void theErrorPageCannotBeRequestedDirectly() throws Exception {
        newClient().get("/error").andExpect(status().isUnauthorized());
        registerAndLogin("direct-error").client().get("/error").andExpect(status().isForbidden());
    }

    /** No staff routes exist before B1-11, and until then this path must give nothing away. */
    @Test
    void theAdminPathIsClosed() throws Exception {
        newClient().get("/api/admin/products").andExpect(status().isUnauthorized());
        registerAndLogin("admin-path").client().get("/api/admin/products")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
