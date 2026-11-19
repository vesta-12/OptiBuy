package kz.optibuy.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient.FilePart;
import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.routes.RouteWorld;

/**
 * Upload and download of product pictures (D-32), with the {@code db} store, which is the default. The type is judged by the
 * first bytes; the size, the permission and the organization are checked; the content is for any signed-in user.
 */
class FilesApiTests extends IntegrationTestSupport {

    static final byte[] PNG = RouteWorld.PNG;
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1};
    static final byte[] WEBP = {'R', 'I', 'F', 'F', 4, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};

    private TestUser owner;
    private UUID org;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("files-owner");
        org = createOrganization(owner, "Файлы " + UUID.randomUUID(), "SUPPLIER");
    }

    static FilePart image(String filename, String declaredType, byte[] content, String purpose) {
        return new FilePart("file", filename, declaredType, content, Map.of("purpose", purpose));
    }

    private ResultActions upload(TestUser who, UUID organization, FilePart part) throws Exception {
        return who.client().send(HttpMethod.POST, "/api/organizations/" + organization + "/files", part);
    }

    private static byte[] padded(byte[] start, int size) {
        byte[] bytes = Arrays.copyOf(start, size);
        return bytes;
    }

    // ------------------------------------------------------------------------------------------------ upload

    @Test
    void aPictureIsReadyAndItsContentIsServedWithTheRightHeaders() throws Exception {
        ResultActions created = upload(owner, org, image("photo.png", "image/png", PNG, "PRODUCT_IMAGE")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("photo.png"))
                .andExpect(jsonPath("$.contentType").value("image/png"))
                .andExpect(jsonPath("$.size").value(PNG.length))
                .andExpect(jsonPath("$.purpose").value("PRODUCT_IMAGE"))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.uploadedAt").isNotEmpty());
        String id = JsonPath.read(body(created), "$.id");

        // the bytes are in the database store and the key is the id, never the name
        assertThat(jdbc.queryForObject("select storage_key from stored_file where id = ?::uuid", String.class, id)).isEqualTo(id);
        assertThat(jdbc.queryForObject("select count(*) from stored_file_blob where file_id = ?::uuid", Long.class, id)).isEqualTo(1);

        // any signed-in user reads it: here a user of another organization
        TestUser stranger = registerAndLogin("files-stranger");
        ResultActions content = stranger.client().get("/api/files/" + id + "/content").andExpect(status().isOk());
        assertThat(content.andReturn().getResponse().getContentAsByteArray()).isEqualTo(PNG);
        assertThat(content.andReturn().getResponse().getContentType()).isEqualTo("image/png");
        assertThat(content.andReturn().getResponse().getHeader("Cache-Control")).isEqualTo("private, max-age=31536000, immutable");
        assertThat(content.andReturn().getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @Test
    void jpegAndWebpAreAcceptedToo() throws Exception {
        upload(owner, org, image("a.jpg", "image/jpeg", JPEG, "PRODUCT_IMAGE")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/jpeg"));
        upload(owner, org, image("b.webp", "image/webp", WEBP, "PRODUCT_IMAGE")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/webp"));
    }

    @Test
    void theTypeIsJudgedByTheContentNotByTheNameOrTheDeclaredType() throws Exception {
        byte[] text = "not a picture at all".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        upload(owner, org, image("photo.png", "image/png", text, "PRODUCT_IMAGE")).andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
        // a PDF, a GIF and an empty "RIFF" that is not WEBP
        upload(owner, org, image("doc.jpg", "image/jpeg", "%PDF-1.7 ....".getBytes(java.nio.charset.StandardCharsets.UTF_8), "PRODUCT_IMAGE"))
                .andExpect(status().isUnsupportedMediaType());
        upload(owner, org, image("a.png", "image/png", "GIF89a......".getBytes(java.nio.charset.StandardCharsets.UTF_8), "PRODUCT_IMAGE"))
                .andExpect(status().isUnsupportedMediaType());
        upload(owner, org, image("a.webp", "image/webp", "RIFFxxxxWAVE....".getBytes(java.nio.charset.StandardCharsets.UTF_8), "PRODUCT_IMAGE"))
                .andExpect(status().isUnsupportedMediaType());
        // a real picture keeps its real type whatever the client said
        upload(owner, org, image("cheat.txt", "text/plain", PNG, "PRODUCT_IMAGE")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/png")).andExpect(jsonPath("$.name").value("cheat.txt"));
    }

    @Test
    void twoMegabytesAreTheLimit() throws Exception {
        long before = jdbc.queryForObject("select count(*) from stored_file where organization_id = ?", Long.class, org);
        upload(owner, org, image("big.png", "image/png", padded(PNG, 2 * 1024 * 1024 + 1), "PRODUCT_IMAGE"))
                .andExpect(status().isContentTooLarge()).andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
        assertThat(jdbc.queryForObject("select count(*) from stored_file where organization_id = ?", Long.class, org)).isEqualTo(before);

        upload(owner, org, image("edge.png", "image/png", padded(PNG, 2 * 1024 * 1024), "PRODUCT_IMAGE")).andExpect(status().isCreated());
    }

    @Test
    void thePermissionAndTheOrganizationAreChecked() throws Exception {
        FilePart part = image("photo.png", "image/png", PNG, "PRODUCT_IMAGE");
        TestUser analyst = registerAndLogin("files-analyst");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", analyst.email(), "role", "MEMBER"));
        upload(analyst, org, part).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        TestUser stranger = registerAndLogin("files-stranger2");
        UUID other = createOrganization(stranger, "Чужие " + UUID.randomUUID(), "SUPPLIER");
        upload(stranger, org, part).andExpect(status().isNotFound());
        upload(owner, other, part).andExpect(status().isNotFound());
        upload(owner, UUID.randomUUID(), part).andExpect(status().isNotFound());
        newClient().send(HttpMethod.POST, "/api/organizations/" + org + "/files", part).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from stored_file where organization_id in (?, ?)", Long.class, org, other)).isZero();
    }

    @Test
    void onlyProductPicturesCanBeUploadedYet() throws Exception {
        upload(owner, org, image("a.png", "image/png", PNG, "DOCUMENT")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED")).andExpect(jsonPath("$.errors[0].field").value("purpose"));
        upload(owner, org, image("a.png", "image/png", PNG, "LOGO")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        upload(owner, org, image("a.png", "image/png", PNG, "NOT_A_PURPOSE")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        // no file, no purpose
        owner.client().send(HttpMethod.POST, "/api/organizations/" + org + "/files",
                new FilePart("other", "a.png", "image/png", PNG, Map.of("purpose", "PRODUCT_IMAGE"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("file"));
        owner.client().send(HttpMethod.POST, "/api/organizations/" + org + "/files",
                new FilePart("file", "a.png", "image/png", PNG, Map.of())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("purpose"));
    }

    @Test
    void theNameIsCleanedOfPathsAndControlCharacters() throws Exception {
        upload(owner, org, image("../../etc/passwd.png", "image/png", PNG, "PRODUCT_IMAGE")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("passwd.png"));
        upload(owner, org, image("C:\\fakepath\\ми\u0000лк\u202Eо.png", "image/png", PNG, "PRODUCT_IMAGE")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("ми лк о.png"));
        upload(owner, org, image("..", "image/png", PNG, "PRODUCT_IMAGE")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("image.png"));
    }

    // ------------------------------------------------------------------------------------------------ content

    @Test
    void theContentNeedsASessionAndAnUnknownFileIsNotFound() throws Exception {
        String id = JsonPath.read(body(upload(owner, org, image("a.png", "image/png", PNG, "PRODUCT_IMAGE"))), "$.id");

        newClient().get("/api/files/" + id + "/content").andExpect(status().isUnauthorized());
        owner.client().get("/api/files/" + UUID.randomUUID() + "/content").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        owner.client().get("/api/files/not-an-id/content").andExpect(status().isBadRequest());
    }

    @Test
    void onlyProductPicturesAreServedHere() throws Exception {
        UUID document = UUID.randomUUID();
        jdbc.update("insert into stored_file (id, organization_id, purpose, name, content_type, size_bytes, storage_key, created_at) "
                + "values (?, ?, 'DOCUMENT', 'd.pdf', 'application/pdf', 3, ?, now())", document, org, document.toString());
        jdbc.update("insert into stored_file_blob (file_id, bytes) values (?, ?)", document, new byte[] {1, 2, 3});

        owner.client().get("/api/files/" + document + "/content").andExpect(status().isNotFound());
    }

    @Test
    void aFileWhoseBytesAreGoneIsNotFound() throws Exception {
        String id = JsonPath.read(body(upload(owner, org, image("a.png", "image/png", PNG, "PRODUCT_IMAGE"))), "$.id");
        jdbc.update("delete from stored_file_blob where file_id = ?::uuid", id);

        owner.client().get("/api/files/" + id + "/content").andExpect(status().isNotFound());
    }
}
