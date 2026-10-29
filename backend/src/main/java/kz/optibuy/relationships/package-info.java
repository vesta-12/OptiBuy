/**
 * Relationships: favorites, cooperation, proposals and messages between cafés and suppliers.
 * <p>
 * <b>Owns:</b> favorite suppliers of a café, cooperation records and terms agreed outside the
 * platform, proposals, contact channels of a supplier relationship.
 * <p>
 * <b>Exposes</b> (base package only): whether a supplier is a "my supplier" of a café, used by
 * {@code optimization} to restrict the allowed suppliers.
 * <p>
 * The product contract (section 11) excludes a built-in chat from the MVP. Whether "messages" in
 * this module means anything beyond external-channel request records is an open question.
 * <p>
 * <b>May depend on:</b> {@code identity} (organization access), {@code catalog}, {@code shared}.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Relationships", allowedDependencies = {"identity", "catalog", "shared"})
package kz.optibuy.relationships;

import org.springframework.modulith.ApplicationModule;
