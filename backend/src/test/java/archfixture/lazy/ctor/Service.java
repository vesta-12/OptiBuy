package archfixture.lazy.ctor;

import org.springframework.context.annotation.Lazy;

public class Service {

    public Service(@Lazy Object dependency) {
    }
}
