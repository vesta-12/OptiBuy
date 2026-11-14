package kz.optibuy.contract;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Loads the contract fixtures (reference answers) from {@code docs/api/fixtures} of the repository. */
public final class ContractFixtures {

    /** The Maven working directory of the tests is {@code backend/}. */
    private static final Path ROOT = Path.of("..", "docs", "api", "fixtures");

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private ContractFixtures() {
    }

    /** A fixture file: its envelope and the {@code body} that is compared with the real response. */
    public record Fixture(String name, String endpoint, int status, String type, JsonNode body) {

        /** The {@code code} of a Problem fixture, or {@code null}. */
        public String problemCode() {
            return "Problem".equals(type) && body.get("code") != null ? body.get("code").asString() : null;
        }
    }

    /** @param name relative name without extension, e.g. {@code identity/auth-me} */
    public static Fixture load(String name) {
        if (!Files.isDirectory(ROOT)) {
            throw new IllegalStateException("The contract fixtures folder is missing: "
                    + ROOT.toAbsolutePath().normalize()
                    + " (tests must run with backend/ as the working directory)");
        }
        Path file = ROOT.resolve(name + ".json");
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("No such contract fixture: " + file.toAbsolutePath().normalize());
        }
        try {
            JsonNode envelope = MAPPER.readTree(Files.readString(file, StandardCharsets.UTF_8));
            return new Fixture(name, envelope.get("endpoint").asString(), envelope.get("status").asInt(),
                    envelope.get("type").asString(), envelope.get("body"));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the contract fixture " + file, e);
        }
    }
}
