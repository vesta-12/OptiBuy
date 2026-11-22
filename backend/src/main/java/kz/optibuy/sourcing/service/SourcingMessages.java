package kz.optibuy.sourcing.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.sourcing.service.source.CandidateAssembler.Reason;

/**
 * The texts of the module in the language of the request: the message the cafe sends to a supplier, the reasons why a
 * candidate fits, the invitation a supplier gets. Texts are in {@code messages_ru} and {@code messages_kk}.
 */
@Component
class SourcingMessages {

    private final ApiMessages messages;

    SourcingMessages(ApiMessages messages) {
        this.messages = messages;
    }

    /**
     * Greeting, what is wanted, how much, the note of the cafe, delivery and price, the source. No name of the cafe: it writes
     * from its own account.
     */
    String requestMessage(String query, String quantity, String note, Locale language) {
        List<String> lines = new ArrayList<>();
        lines.add(text("SOURCING.message.greeting", language));
        lines.add(text("SOURCING.message.looking", language, query));
        if (quantity != null) {
            lines.add(text("SOURCING.message.need", language, quantity));
        }
        if (note != null) {
            lines.add(note);
        }
        lines.add(text("SOURCING.message.delivery", language));
        lines.add(text("SOURCING.message.source", language));
        return String.join("\n", lines);
    }

    String reason(Reason reason, Locale language) {
        String argument = reason.argument() == null ? "" : reason.argument();
        return switch (reason.kind()) {
            case RUBRIC -> text("SOURCING.reason.rubric", language, argument);
            case NAME_MATCH -> text("SOURCING.reason.nameMatch", language, argument);
            case RUBRIC_MATCH -> text("SOURCING.reason.rubricMatch", language, argument);
            case SNIPPET_MATCH -> text("SOURCING.reason.snippetMatch", language, argument);
            case PAGE_MATCH -> text("SOURCING.reason.pageMatch", language, argument);
            case WHOLESALE -> text("SOURCING.reason.wholesale", language);
            case DIRECT -> text("SOURCING.reason.direct", language);
            case WEB -> text("SOURCING.reason.web", language);
        };
    }

    /** The anonymous invitation: the product of the query and the link to register; nothing about the cafe. */
    String noticeText(String query, String registerUrl, Locale language) {
        return text("SOURCING.notice.text", language, query, registerUrl);
    }

    String noticeSubject(Locale language) {
        return text("SOURCING.notice.subject", language);
    }

    private String text(String key, Locale language, Object... arguments) {
        return messages.text(key, arguments, language).text();
    }
}
