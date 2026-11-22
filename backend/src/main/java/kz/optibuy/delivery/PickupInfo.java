package kz.optibuy.delivery;

import kz.optibuy.shared.measure.LocalizedText;

/**
 * Pickup (D-38): whether the supplier lets a café pick the order up at the address of the supplier (D-37), and the note of the
 * supplier ("from 9:00 to 18:00, call an hour ahead"). The address is not here: it is the address of the supplier profile.
 */
public record PickupInfo(boolean available, LocalizedText note) {

    public static final PickupInfo NONE = new PickupInfo(false, null);
}
