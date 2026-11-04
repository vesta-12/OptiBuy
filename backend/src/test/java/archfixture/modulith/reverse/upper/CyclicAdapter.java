package archfixture.modulith.reverse.upper;

import archfixture.modulith.reverse.lower.Facade;
import archfixture.modulith.reverse.lower.Lookup;

/** Legal between modules, wrong between beans: the module check cannot see the difference. */
public class CyclicAdapter implements Lookup {

    public CyclicAdapter(Facade facade) {
    }
}
