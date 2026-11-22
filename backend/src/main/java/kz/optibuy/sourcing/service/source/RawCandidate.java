package kz.optibuy.sourcing.service.source;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What one source found, before scoring. {@code snippet} is the text of the search hit, {@code pageText} the text of the
 * candidate's page if it was fetched. Both are data: they are only searched for words and contacts, never obeyed.
 */
public record RawCandidate(String name, String address, String sourceUrl, CandidateSource source, List<String> rubrics,
        List<RawContact> contacts, String snippet, String pageText) {

    public RawCandidate {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(source, "source");
        rubrics = List.copyOf(rubrics);
        contacts = List.copyOf(contacts);
        snippet = snippet == null ? "" : snippet;
        pageText = pageText == null ? "" : pageText;
    }

    public RawCandidate withContacts(List<RawContact> more) {
        List<RawContact> all = new ArrayList<>(contacts);
        for (RawContact contact : more) {
            if (!all.contains(contact)) {
                all.add(contact);
            }
        }
        return new RawCandidate(name, address, sourceUrl, source, rubrics, all, snippet, pageText);
    }

    public RawCandidate withPageText(String text) {
        return new RawCandidate(name, address, sourceUrl, source, rubrics, contacts, snippet, text);
    }

    public boolean has(SourcingChannel channel) {
        return contacts.stream().anyMatch(contact -> contact.channel() == channel);
    }

    /** Names and contacts of a candidate are data of a business: not in a log. */
    @Override
    public String toString() {
        return "RawCandidate[" + source + "]";
    }
}
