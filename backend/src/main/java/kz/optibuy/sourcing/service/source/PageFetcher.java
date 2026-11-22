package kz.optibuy.sourcing.service.source;

import java.util.Optional;

/** Reads a page of a found supplier or of a search hit. The answer is data for {@link ContactExtractor}, never instructions. */
public interface PageFetcher {

    /** @return the HTML of the page, or empty if it may not be fetched, did not answer in time or is not a web page */
    Optional<String> fetch(String url);
}
