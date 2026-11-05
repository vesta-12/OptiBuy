package archfixture.modulith.reverse.lower;

/** Uses the lookup, so an adapter that needs this class forms a cycle between beans. */
public class Facade {

    public final Lookup lookup;

    public Facade(Lookup lookup) {
        this.lookup = lookup;
    }
}
