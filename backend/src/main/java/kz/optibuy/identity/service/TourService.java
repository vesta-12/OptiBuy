package kz.optibuy.identity.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.persistence.UserTourRepository;
import kz.optibuy.shared.api.FieldValidationException;

/** Onboarding tour state (D-31). A user is only ever read or written by their own id. */
@Service
public class TourService {

    public static final int MAX_SEEN = 50;

    private static final Pattern KEY = Pattern.compile("[a-z][a-z-]{0,39}");

    public record State(boolean active, List<String> seen) {
    }

    private final UserTourRepository tours;

    TourService(UserTourRepository tours) {
        this.tours = tours;
    }

    /** Called by the registration, inside its transaction. */
    @Transactional
    public void startFor(UUID userId) {
        tours.upsert(userId, true, "{}");
    }

    /** A user without a row (registered before D-31) has no tour: {@code {active: false, seen: []}}. */
    @Transactional(readOnly = true)
    public State of(UUID userId) {
        return tours.findById(userId).map(t -> new State(t.isActive(), List.copyOf(t.getSeen())))
                .orElseGet(() -> new State(false, List.of()));
    }

    /**
     * @throws FieldValidationException 400 {@code VALIDATION_FAILED} when a key has a wrong format or there are
     *         more than {@link #MAX_SEEN} different keys
     */
    @Transactional
    public State replace(UUID userId, boolean active, List<String> seen) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String key : seen) {
            if (key == null || !KEY.matcher(key).matches()) {
                throw new FieldValidationException("seen", "VALIDATION.invalid");
            }
            unique.add(key);
        }
        if (unique.size() > MAX_SEEN) {
            throw new FieldValidationException("seen", "VALIDATION.invalid");
        }
        List<String> keys = List.copyOf(unique);
        tours.upsert(userId, active, "{" + String.join(",", keys) + "}");
        return new State(active, keys);
    }
}
