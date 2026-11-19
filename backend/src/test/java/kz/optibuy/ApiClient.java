package kz.optibuy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.json.JsonMapper;

/**
 * A tiny browser stand-in for tests: it sends requests through the real servlet filter chain
 * (Spring Session, Spring Security, CSRF) and keeps a cookie jar the way a browser does.
 * <ul>
 *   <li>Every response's {@code Set-Cookie} headers update the jar (a cleared cookie is removed).</li>
 *   <li>State-changing requests carry {@code X-XSRF-TOKEN} taken from the {@code XSRF-TOKEN} cookie,
 *       which is first obtained from {@code GET /api/auth/csrf} when the jar has none. This is the
 *       flow documented for the SPA. The {@code ...WithoutCsrf} and explicit-token variants exist
 *       to test the rejection.</li>
 * </ul>
 */
public final class ApiClient {

    /**
     * Name of the session cookie. In MockMvc tests there is no embedded server, so Spring Boot does
     * not apply {@code server.servlet.session.cookie.*} and the cookie is called {@code SESSION};
     * {@code RealServerTests} checks the production name and attributes over real HTTP.
     */
    private static final List<String> SESSION_COOKIE_NAMES = List.of("OPTIBUY_SESSION", "SESSION");
    public static final String CSRF_COOKIE = "XSRF-TOKEN";
    public static final String CSRF_HEADER = "X-XSRF-TOKEN";

    private final MockMvc mockMvc;
    private final JsonMapper json;
    private final Map<String, String> cookies = new LinkedHashMap<>();
    private final Map<String, String> headers = new LinkedHashMap<>();

    public ApiClient(MockMvc mockMvc, JsonMapper json) {
        this.mockMvc = mockMvc;
        this.json = json;
    }

    public ResultActions get(String uri) throws Exception {
        return send(HttpMethod.GET, uri, null, CsrfMode.AUTOMATIC, null);
    }

    public ResultActions post(String uri, Object body) throws Exception {
        return send(HttpMethod.POST, uri, body, CsrfMode.AUTOMATIC, null);
    }

    public ResultActions patch(String uri, Object body) throws Exception {
        return send(HttpMethod.PATCH, uri, body, CsrfMode.AUTOMATIC, null);
    }

    public ResultActions delete(String uri) throws Exception {
        return send(HttpMethod.DELETE, uri, null, CsrfMode.AUTOMATIC, null);
    }

    public ResultActions send(HttpMethod method, String uri, Object body) throws Exception {
        return send(method, uri, body, CsrfMode.AUTOMATIC, null);
    }

    public ResultActions sendWithoutCsrf(HttpMethod method, String uri, Object body) throws Exception {
        return send(method, uri, body, CsrfMode.NONE, null);
    }

    public ResultActions sendWithCsrfToken(HttpMethod method, String uri, Object body, String token) throws Exception {
        return send(method, uri, body, CsrfMode.EXPLICIT, token);
    }

    public ResultActions postWithoutCsrf(String uri, Object body) throws Exception {
        return send(HttpMethod.POST, uri, body, CsrfMode.NONE, null);
    }

    public ResultActions postWithCsrfToken(String uri, Object body, String token) throws Exception {
        return send(HttpMethod.POST, uri, body, CsrfMode.EXPLICIT, token);
    }

    /** A request with an exact raw body and no CSRF handling beyond the automatic header. */
    public ResultActions postRaw(String uri, String rawBody) throws Exception {
        return send(HttpMethod.POST, uri, rawBody, CsrfMode.AUTOMATIC, null);
    }

    /** A header sent with every request of this client from now on. Replaces an earlier value. */
    public ApiClient withHeader(String name, String value) {
        headers.put(name, value);
        return this;
    }

    /** Stops sending a header set with {@link #withHeader}. */
    public ApiClient withoutHeader(String name) {
        headers.remove(name);
        return this;
    }

    public String cookie(String name) {
        return cookies.get(name);
    }

    public String sessionCookie() {
        return SESSION_COOKIE_NAMES.stream().map(cookies::get).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private String sessionCookieName() {
        return SESSION_COOKIE_NAMES.stream().filter(cookies::containsKey).findFirst().orElse(SESSION_COOKIE_NAMES.getFirst());
    }

    public ApiClient withCookie(String name, String value) {
        cookies.put(name, value);
        return this;
    }

    /** A new client (own jar) that presents the same session cookie. */
    public ApiClient copyOfSession() {
        return new ApiClient(mockMvc, json).withCookie(sessionCookieName(), sessionCookie());
    }

    /** The raw {@code Set-Cookie} headers that set or clear the session cookie. */
    public static List<String> sessionSetCookies(ResultActions result) {
        List<String> found = new ArrayList<>();
        SESSION_COOKIE_NAMES.forEach(name -> found.addAll(setCookies(result, name)));
        return found;
    }

    /** The raw {@code Set-Cookie} headers of a response for one cookie name. */
    public static List<String> setCookies(ResultActions result, String name) {
        List<String> found = new ArrayList<>();
        for (String header : result.andReturn().getResponse().getHeaders("Set-Cookie")) {
            if (header.startsWith(name + "=")) {
                found.add(header);
            }
        }
        return found;
    }

    /**
     * A file sent as {@code multipart/form-data} (M-04): the body of a call in place of JSON. {@code fields} are the other
     * parts of the form, plain text (D-32: {@code purpose}).
     */
    public record FilePart(String name, String filename, String contentType, byte[] content, Map<String, String> fields) {

        public FilePart(String name, String filename, String contentType, byte[] content) {
            this(name, filename, contentType, content, Map.of());
        }
    }

    private ResultActions send(HttpMethod method, String uri, Object body, CsrfMode csrfMode, String explicitToken)
            throws Exception {
        org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder<?> request = body instanceof FilePart part
                ? multipart(method, uri, part).accept(MediaType.APPLICATION_JSON)
                : MockMvcRequestBuilders.request(method, uri).accept(MediaType.APPLICATION_JSON);
        if (body != null && !(body instanceof FilePart)) {
            request.contentType(MediaType.APPLICATION_JSON)
                    .content(body instanceof String raw ? raw : json.writeValueAsString(body));
        }
        if (csrfMode == CsrfMode.AUTOMATIC && changesState(method)) {
            request.header(CSRF_HEADER, csrfToken());
        } else if (csrfMode == CsrfMode.EXPLICIT) {
            request.header(CSRF_HEADER, explicitToken);
        }
        return perform(request);
    }

    private static org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder multipart(HttpMethod method,
            String uri, FilePart part) {
        org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder builder = MockMvcRequestBuilders
                .multipart(method, uri)
                .file(new org.springframework.mock.web.MockMultipartFile(part.name(), part.filename(), part.contentType(), part.content()));
        part.fields().forEach(builder::param);
        return builder;
    }

    /** A POST with a body of another media type (to test 415) and the normal CSRF header. */
    public ResultActions postWithContentType(String uri, MediaType contentType, String rawBody) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.post(uri)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(contentType)
                .content(rawBody)
                .header(CSRF_HEADER, csrfToken());
        return perform(request);
    }

    private ResultActions perform(org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        cookies.forEach((name, value) -> request.cookie(new Cookie(name, value)));
        headers.forEach(request::header);
        ResultActions result = mockMvc.perform(request);
        remember(result.andReturn().getResponse());
        return result;
    }

    private String csrfToken() throws Exception {
        if (!cookies.containsKey(CSRF_COOKIE)) {
            send(HttpMethod.GET, "/api/auth/csrf", null, CsrfMode.NONE, null);
        }
        return cookies.get(CSRF_COOKIE);
    }

    private void remember(HttpServletResponse response) {
        for (String header : response.getHeaders("Set-Cookie")) {
            String pair = header.contains(";") ? header.substring(0, header.indexOf(';')) : header;
            int separator = pair.indexOf('=');
            String name = pair.substring(0, separator).strip();
            String value = pair.substring(separator + 1).strip();
            boolean expired = header.toLowerCase(Locale.ROOT).contains("max-age=0") || value.isEmpty();
            if (expired) {
                cookies.remove(name);
            } else {
                cookies.put(name, value);
            }
        }
    }

    private static boolean changesState(HttpMethod method) {
        return !(method == HttpMethod.GET || method == HttpMethod.HEAD || method == HttpMethod.OPTIONS
                || method == HttpMethod.TRACE);
    }

    private enum CsrfMode { AUTOMATIC, NONE, EXPLICIT }
}
