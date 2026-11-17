package kz.optibuy.procurement.api;

import java.util.UUID;

import jakarta.validation.constraints.Size;

import kz.optibuy.procurement.service.CartInput.NewCart;

/** {@code {branchId?: Uuid, title?: string}}: a need may be started without a branch (C-01). */
public record CreateCartRequest(UUID branchId, @Size(max = 200) String title) {

    NewCart toService() {
        return new NewCart(branchId, title);
    }
}
