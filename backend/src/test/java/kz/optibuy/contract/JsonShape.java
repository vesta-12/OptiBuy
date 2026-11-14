package kz.optibuy.contract;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import tools.jackson.databind.JsonNode;

/**
 * Compares the shape (field set and value kinds) of a real JSON answer with a contract fixture body.
 * <ul>
 *   <li>Objects have exactly the same keys.</li>
 *   <li>A value's kind (string, number, boolean, object, array) matches; {@code null} on either side matches any kind,
 *       because a nullable field shows only one sample in the fixture.</li>
 *   <li>Every element of an actual array is compared with the FIRST element of the fixture array. An empty fixture
 *       array accepts anything; a non-empty fixture array with an empty actual one is fine.</li>
 * </ul>
 */
public final class JsonShape {

    private JsonShape() {
    }

    /** Differences with JSON paths; empty when the shapes match. */
    public static List<String> differences(JsonNode actual, JsonNode expected) {
        List<String> found = new ArrayList<>();
        compare("$", actual, expected, found);
        return found;
    }

    private static void compare(String path, JsonNode actual, JsonNode expected, List<String> found) {
        if (actual == null || actual.isNull() || expected == null || expected.isNull()) {
            return;
        }
        String actualKind = kind(actual);
        String expectedKind = kind(expected);
        if (!actualKind.equals(expectedKind)) {
            found.add(path + ": expected " + expectedKind + ", got " + actualKind);
            return;
        }
        if (actual.isObject()) {
            compareObjects(path, actual, expected, found);
        } else if (actual.isArray() && expected.size() > 0) {
            JsonNode sample = expected.get(0);
            for (int i = 0; i < actual.size(); i++) {
                compare(path + "[" + i + "]", actual.get(i), sample, found);
            }
        }
    }

    private static void compareObjects(String path, JsonNode actual, JsonNode expected, List<String> found) {
        Set<String> actualKeys = keys(actual);
        Set<String> expectedKeys = keys(expected);
        for (String key : expectedKeys) {
            if (!actualKeys.contains(key)) {
                found.add(path + "." + key + ": missing");
            }
        }
        for (String key : actualKeys) {
            if (!expectedKeys.contains(key)) {
                found.add(path + "." + key + ": not in the contract");
            }
        }
        for (String key : expectedKeys) {
            if (actualKeys.contains(key)) {
                compare(path + "." + key, actual.get(key), expected.get(key), found);
            }
        }
    }

    private static Set<String> keys(JsonNode object) {
        Set<String> keys = new TreeSet<>();
        for (Map.Entry<String, JsonNode> entry : object.properties()) {
            keys.add(entry.getKey());
        }
        return keys;
    }

    private static String kind(JsonNode node) {
        if (node.isString()) {
            return "string";
        }
        if (node.isNumber()) {
            return "number";
        }
        if (node.isBoolean()) {
            return "boolean";
        }
        if (node.isObject()) {
            return "object";
        }
        if (node.isArray()) {
            return "array";
        }
        return node.getNodeType().name().toLowerCase(Locale.ROOT);
    }
}
