package archfixture.controllers.conditional;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.RestController;

/** Deliberately wrong: a controller that is there only under a profile. */
@RestController
@Profile("production")
public class ByProfile {
}
