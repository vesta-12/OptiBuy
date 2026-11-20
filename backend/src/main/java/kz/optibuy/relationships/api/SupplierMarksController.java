package kz.optibuy.relationships.api;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.relationships.service.SupplierMarks;
import kz.optibuy.relationships.service.SupplierMarks.Marks;

/** "My suppliers" and the black list of a cafe ({@code docs/api/05-relationships.md}, D-35). */
@RestController
@RequestMapping("/api/organizations/{organizationId}/supplier-marks")
class SupplierMarksController {

    private final SupplierMarks marks;

    SupplierMarksController(SupplierMarks marks) {
        this.marks = marks;
    }

    @GetMapping
    Marks list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
        return marks.list(organizationId, user.id());
    }

    /** A new mark replaces the old one; the answer is all the marks of the cafe. */
    @PutMapping("/{supplierId}")
    Marks put(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID supplierId, @Valid @RequestBody MarkRequest body) {
        return marks.put(organizationId, user.id(), supplierId, body.mark());
    }

    @DeleteMapping("/{supplierId}")
    Marks remove(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID supplierId) {
        return marks.remove(organizationId, user.id(), supplierId);
    }
}
