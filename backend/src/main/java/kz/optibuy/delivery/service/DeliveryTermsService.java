package kz.optibuy.delivery.service;

import static kz.optibuy.identity.Permission.DELIVERY_MANAGE;
import static kz.optibuy.identity.Permission.SUPPLIER_DATA_READ;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.persistence.EntityManager;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.delivery.DeliveryTermsDirectory;
import kz.optibuy.delivery.DeliveryTermsInfo;
import kz.optibuy.delivery.MinimumOrderInfo;
import kz.optibuy.delivery.PickupInfo;
import kz.optibuy.delivery.ZoneTermsInfo;
import kz.optibuy.delivery.persistence.DeliveryTerms;
import kz.optibuy.delivery.persistence.DeliveryTermsRepository;
import kz.optibuy.delivery.persistence.DeliveryZoneTerms;
import kz.optibuy.delivery.persistence.DeliveryZoneTermsRepository;
import kz.optibuy.reference.DeliveryZoneDirectory;
import kz.optibuy.reference.DeliveryZoneRef;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;
import kz.optibuy.supplier.OwnSupplier;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * The delivery terms of a supplier in its cabinet (F-SUP-07, D-09). Every method starts with the access check of
 * {@link SupplierDirectory#authorizeOwn}. A PUT replaces all the zone rows. The supplier says what it knows:
 * what it does not say stays {@code UNKNOWN}, and {@code FREE} is only ever what was sent.
 */
@Service
public class DeliveryTermsService {

    static final int MAX_ZONES = 100;
    static final int MAX_NOTES = 2000;
    static final int MAX_PICKUP_NOTE = 500;

    private static final List<String> WEEK = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
    private static final Set<String> COST_KINDS = Set.of("FIXED", "FREE", "FREE_FROM", "BY_AGREEMENT", "UNKNOWN");
    private static final Set<String> MINIMUM_KINDS = Set.of("NONE", "AMOUNT", "UNKNOWN");
    private static final Pattern TIME = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");

    /** One zone of a PUT as it came. {@code costKind} {@code null} means the rule was not sent: it is {@code UNKNOWN}. */
    public record ZoneInput(UUID zoneId, String costKind, Money cost, Money threshold, Money otherwise,
            Integer leadTimeDays, List<String> deliveryDays, String cutoffTime) {
    }

    public record MinimumOrderInput(String kind, Money amount, Tri includesDelivery) {
    }

    /** D-38: pickup terms of a PUT. */
    public record PickupInput(boolean available, LocalizedText note) {
    }

    /** What a PUT sends, without the version. {@code pickup} {@code null}: not sent, the stored pickup terms stay. */
    public record Replacement(List<ZoneInput> zones, MinimumOrderInput minimumOrder, LocalizedText notes, PickupInput pickup) {
    }

    /** A zone of the terms with the zone itself, whose name the caller shows in the language of the request. */
    public record ZoneView(ZoneTermsInfo terms, DeliveryZoneRef zone) {
    }

    /** The terms as the cabinet shows them; a supplier that has filled in nothing has no zones, version 0 and an unknown minimum. */
    public record TermsView(List<ZoneView> zones, MinimumOrderInfo minimumOrder, PickupInfo pickup, LocalizedText notes,
            Instant updatedAt, long version) {
    }

    private final SupplierDirectory suppliers;
    private final DeliveryTermsDirectory directory;
    private final DeliveryTermsRepository terms;
    private final DeliveryZoneTermsRepository zoneTerms;
    private final DeliveryZoneDirectory zones;
    private final EntityManager entityManager;

    DeliveryTermsService(SupplierDirectory suppliers, DeliveryTermsDirectory directory, DeliveryTermsRepository terms,
            DeliveryZoneTermsRepository zoneTerms, DeliveryZoneDirectory zones, EntityManager entityManager) {
        this.suppliers = suppliers;
        this.directory = directory;
        this.terms = terms;
        this.zoneTerms = zoneTerms;
        this.zones = zones;
        this.entityManager = entityManager;
    }

    /** The profile of the supplier is made on first use, so this writes once, like the profile does. */
    @Transactional
    public TermsView get(UUID organizationId, UUID userId) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, SUPPLIER_DATA_READ);
        return view(own.id());
    }

    /** {@code clientVersion} is the version the user saw; {@code 0} for a supplier that has never saved its terms. */
    @Transactional
    public TermsView replace(UUID organizationId, UUID userId, Replacement replacement, long clientVersion) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, DELIVERY_MANAGE);
        List<DeliveryZoneTerms> rows = checkedZones(own.id(), replacement.zones());
        MinimumOrderInput minimum = checkedMinimumOrder(replacement.minimumOrder());
        String russianNotes = null;
        String kazakhNotes = null;
        if (replacement.notes() != null) {
            if (replacement.notes().ru().length() > MAX_NOTES) {
                throw new FieldValidationException("notes.ru", "VALIDATION.tooLong");
            }
            if (replacement.notes().kk() != null && replacement.notes().kk().length() > MAX_NOTES) {
                throw new FieldValidationException("notes.kk", "VALIDATION.tooLong");
            }
            russianNotes = replacement.notes().ru();
            kazakhNotes = replacement.notes().kk();
        }

        PickupInput pickup = replacement.pickup();
        String pickupNoteRu = null;
        String pickupNoteKk = null;
        if (pickup != null && pickup.note() != null) {
            if (pickup.note().ru().length() > MAX_PICKUP_NOTE) {
                throw new FieldValidationException("pickup.note.ru", "VALIDATION.tooLong");
            }
            if (pickup.note().kk() != null && pickup.note().kk().length() > MAX_PICKUP_NOTE) {
                throw new FieldValidationException("pickup.note.kk", "VALIDATION.tooLong");
            }
            pickupNoteRu = pickup.note().ru();
            pickupNoteKk = pickup.note().kk();
        }

        DeliveryTerms row = terms.findById(own.id()).orElse(null);
        VersionCheck.require(clientVersion, row == null ? 0 : row.getVersion());
        Instant now = Instant.now();
        BigDecimal amount = minimum.amount() == null ? null : minimum.amount().amount();
        String currency = minimum.amount() == null ? null : minimum.amount().currency();
        if (row == null) {
            row = new DeliveryTerms(own.id(), now);
            row.replace(minimum.kind(), amount, currency, minimum.includesDelivery().name(), russianNotes, kazakhNotes, now);
            entityManager.persist(row);
            entityManager.flush();
            // a row is born with version 0, which is also what a client that saw nothing holds: a second write moves
            // it on, so that a client with the version of the empty terms can no longer overwrite these
            row.replace(minimum.kind(), amount, currency, minimum.includesDelivery().name(), russianNotes, kazakhNotes,
                    Instant.now());
        } else {
            zoneTerms.deleteAllOf(own.id());
            row.replace(minimum.kind(), amount, currency, minimum.includesDelivery().name(), russianNotes, kazakhNotes, now);
        }
        if (pickup != null) {
            row.replacePickup(pickup.available(), pickupNoteRu, pickupNoteKk);
        }
        rows.forEach(entityManager::persist);
        entityManager.flush();
        return view(own.id());
    }

    private TermsView view(UUID supplierId) {
        return directory.termsOf(supplierId).map(this::view).orElseGet(() ->
                new TermsView(List.of(), new MinimumOrderInfo("UNKNOWN", null, Tri.UNKNOWN), PickupInfo.NONE, null, null, 0));
    }

    private TermsView view(DeliveryTermsInfo info) {
        List<ZoneView> views = info.zones().stream().map(zone -> new ZoneView(zone,
                this.zones.find(zone.zoneId()).orElse(null))).toList();
        return new TermsView(views, info.minimumOrder(), info.pickup(), info.notes(), info.updatedAt(), info.version());
    }

    private List<DeliveryZoneTerms> checkedZones(UUID supplierId, List<ZoneInput> inputs) {
        if (inputs.size() > MAX_ZONES) {
            throw new FieldValidationException("zones", "VALIDATION.tooMany");
        }
        List<DeliveryZoneTerms> rows = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < inputs.size(); i++) {
            ZoneInput zone = inputs.get(i);
            String path = "zones[" + i + "]";
            if (zone == null || zone.zoneId() == null) {
                throw new FieldValidationException(path + ".zoneId", "VALIDATION.required");
            }
            if (!seen.add(zone.zoneId())) {
                throw new FieldValidationException(path + ".zoneId", "VALIDATION.duplicate");
            }
            if (zones.findSelectable(zone.zoneId()).isEmpty()) {
                throw new FieldValidationException(path + ".zoneId", "VALIDATION.zoneNotAvailable");
            }
            rows.add(checkedZone(supplierId, zone, path));
        }
        return rows;
    }

    private static DeliveryZoneTerms checkedZone(UUID supplierId, ZoneInput zone, String path) {
        String kind = zone.costKind() == null ? "UNKNOWN" : zone.costKind();
        if (!COST_KINDS.contains(kind)) {
            throw new FieldValidationException(path + ".cost.kind", "VALIDATION.invalid");
        }
        String rule = path + ".cost";
        BigDecimal cost = null;
        BigDecimal threshold = null;
        BigDecimal otherwise = null;
        switch (kind) {
            case "FIXED" -> {
                cost = required(rule + ".cost", zone.cost()).amount();
                nonNegative(rule + ".cost", zone.cost());
                notExpected(rule + ".threshold", zone.threshold());
                notExpected(rule + ".otherwise", zone.otherwise());
            }
            case "FREE_FROM" -> {
                Money from = required(rule + ".threshold", zone.threshold());
                if (!from.isPositive()) {
                    throw new FieldValidationException(rule + ".threshold", "VALIDATION.amountNotPositive");
                }
                threshold = from.amount();
                if (zone.otherwise() != null) {
                    nonNegative(rule + ".otherwise", zone.otherwise());
                    otherwise = zone.otherwise().amount();
                }
                notExpected(rule + ".cost", zone.cost());
            }
            default -> {
                notExpected(rule + ".cost", zone.cost());
                notExpected(rule + ".threshold", zone.threshold());
                notExpected(rule + ".otherwise", zone.otherwise());
            }
        }
        Integer leadTime = zone.leadTimeDays();
        if (leadTime != null && (leadTime < 0 || leadTime > 365)) {
            throw new FieldValidationException(path + ".leadTimeDays", "VALIDATION.leadTimeRange");
        }
        boolean hasMoney = cost != null || threshold != null;
        return new DeliveryZoneTerms(supplierId, zone.zoneId(), kind, cost, threshold, otherwise,
                hasMoney ? Money.KZT : null, leadTime, checkedDays(path + ".deliveryDays", zone.deliveryDays()),
                checkedTime(path + ".cutoffTime", zone.cutoffTime()));
    }

    private static MinimumOrderInput checkedMinimumOrder(MinimumOrderInput input) {
        if (input.kind() == null) {
            throw new FieldValidationException("minimumOrder.kind", "VALIDATION.required");
        }
        if (!MINIMUM_KINDS.contains(input.kind())) {
            throw new FieldValidationException("minimumOrder.kind", "VALIDATION.invalid");
        }
        if (input.kind().equals("AMOUNT")) {
            Money amount = required("minimumOrder.amount", input.amount());
            if (!amount.isPositive()) {
                throw new FieldValidationException("minimumOrder.amount", "VALIDATION.amountNotPositive");
            }
            return new MinimumOrderInput("AMOUNT", amount, input.includesDelivery() == null ? Tri.UNKNOWN : input.includesDelivery());
        }
        notExpected("minimumOrder.amount", input.amount());
        if (input.includesDelivery() != null && input.includesDelivery() != Tri.UNKNOWN) {
            throw new FieldValidationException("minimumOrder.includesDelivery", "VALIDATION.invalid");
        }
        return new MinimumOrderInput(input.kind(), null, Tri.UNKNOWN);
    }

    private static List<String> checkedDays(String field, List<String> days) {
        if (days == null) {
            return null;
        }
        if (days.isEmpty()) {
            // a zone that is served on no day is not served: leave the zone out, or leave the days unknown
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
        Set<String> chosen = new HashSet<>();
        for (int i = 0; i < days.size(); i++) {
            String day = days.get(i);
            if (day == null || !WEEK.contains(day)) {
                throw new FieldValidationException(field + "[" + i + "]", "VALIDATION.invalid");
            }
            chosen.add(day);
        }
        return WEEK.stream().filter(chosen::contains).toList();
    }

    private static LocalTime checkedTime(String field, String time) {
        if (time == null) {
            return null;
        }
        if (!TIME.matcher(time).matches()) {
            throw new FieldValidationException(field, "VALIDATION.timeFormat");
        }
        return LocalTime.parse(time);
    }

    private static Money required(String field, Money money) {
        if (money == null) {
            throw new FieldValidationException(field, "VALIDATION.required");
        }
        return money;
    }

    private static void nonNegative(String field, Money money) {
        if (money.isNegative()) {
            throw new FieldValidationException(field, "VALIDATION.amountNegative");
        }
    }

    private static void notExpected(String field, Money money) {
        if (money != null) {
            throw new FieldValidationException(field, "VALIDATION.amountNotExpected");
        }
    }
}
