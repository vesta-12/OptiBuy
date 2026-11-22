package kz.optibuy.sourcing.service.source;

import java.io.IOException;
import java.util.List;

/**
 * A place that can name suppliers: the 2GIS directory or a web search. Everything outside the process sits behind this
 * interface and {@link ExternalHttp}, so tests use fakes and never touch the network.
 */
public interface SupplierSource {

    /** The role of the source: the search asks the enabled {@code TWOGIS} sources first, then the {@code WEB} ones. */
    CandidateSource kind();

    /** A source without a key is not used; if none is enabled the API answers {@code 503 SOURCING_UNAVAILABLE}. */
    boolean enabled();

    /** @throws IOException the source did not answer; the search goes on without it */
    List<RawCandidate> search(String query) throws IOException;
}
