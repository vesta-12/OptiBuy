package kz.optibuy.procurement.service;

/** The status of a sub-order. Only the user changes it, by a mark ({@link MarkType}); the table of moves is in {@link Purchases}. */
public enum RequestStatus {
    PREPARED, AWAITING_CONFIRMATION, CONFIRMED_BY_USER, CHANGED_BY_USER, DECLINED_BY_USER
}
