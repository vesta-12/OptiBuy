package archfixture.controllers.conditional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.RestController;

/** Deliberately wrong: a controller that is there only under a property. */
@RestController
@ConditionalOnProperty("some.property")
public class ByProperty {
}
