package kz.optibuy.identity.api;

import jakarta.validation.constraints.Size;

/** {@code null} leaves a field as it is; an empty {@code phone} clears it. The phone is checked by the service. */
public record UpdateMeRequest(@Size(max = 200) String displayName, @Size(max = 40) String phone) {
}
