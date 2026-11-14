package kz.optibuy.shared.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** The paths MockMvc does not take: an exception that leaves the chain, the container's own error dispatch. */
@ExtendWith(OutputCaptureExtension.class)
class RequestLogFilterTests {

    private final RequestLogFilter filter = new RequestLogFilter();

    /** Audit A1: the container turns it into a 500 later; the line must not say 200. */
    @Test
    void anExceptionLeavingTheChainIsLoggedAsA500AndRethrown(CapturedOutput output) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/x");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
            throw new ServletException("session store down");
        })).isInstanceOf(ServletException.class);

        assertThat(response.getHeader(RequestIds.HEADER)).isNotBlank();
        // the message only: without Spring Boot's logging setup (a plain unit test) the fields are not printed
        assertThat(output.getAll()).contains("GET UNMATCHED 500");
        assertThat(MDC.get(RequestIds.MDC_KEY)).isNull();
    }

    @Test
    void aRuntimeExceptionToo(CapturedOutput output) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/x");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(output.getAll()).contains("POST UNMATCHED 500");
    }

    /** Audit A4: an error of the container itself comes without a REQUEST pass and still gets an id. */
    @Test
    void anErrorDispatchWithoutARequestPassGetsAnIdOfItsOwn() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");
        request.setDispatcherType(DispatcherType.ERROR);
        MockHttpServletResponse response = new MockHttpServletResponse();
        String[] seen = new String[1];

        filter.doFilter(request, response, (req, res) -> seen[0] = RequestIds.current().orElse(null));

        assertThat(response.getHeader(RequestIds.HEADER)).matches("[0-9a-f-]{36}");
        assertThat(seen[0]).isEqualTo(response.getHeader(RequestIds.HEADER));
        assertThat(MDC.get(RequestIds.MDC_KEY)).isNull();
    }

    @Test
    void anErrorDispatchKeepsTheIdOfItsRequestAndWritesNoSecondLine(CapturedOutput output) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");
        request.setAttribute(RequestIds.ATTRIBUTE, "kept-id-1");
        request.setDispatcherType(DispatcherType.ERROR);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
        });

        assertThat(response.getHeader(RequestIds.HEADER)).isEqualTo("kept-id-1");
        assertThat(output.getAll()).doesNotContain(RequestLogFilter.LOGGER);
    }
}
