package archfixture.values.framework;

import org.springframework.stereotype.Component;

/** Deliberately wrong: a shared value that knows about Spring. */
@Component
public record FrameworkValue(String text) {
}
