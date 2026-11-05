/**
 * Files: metadata of uploaded files, S3 storage, upload and download.
 * <p>
 * <b>Owns:</b> file records and their readiness status, object storage access.
 * <p>
 * <b>Extension point for later</b> ({@code B0-11}): {@code FileAccessPolicy} lives in this package and
 * decides who may download a file with a given purpose. {@code supplier} implements it for
 * {@code VERIFICATION} and {@code LOGO}, {@code catalog} for {@code DOCUMENT} and {@code PRICE_LIST}.
 * There is one implementation per purpose, and a purpose without one is denied, never permitted. The
 * dependency points from the implementers to this module, so it does not form a cycle.
 * <p>
 * <b>May depend on:</b> {@code identity} (permissions), {@code shared}.
 * <p>
 * Not implemented yet. See {@code docs/architecture/backend-plan.md} (section 3.2) and {@code docs/api/}.
 */
@ApplicationModule(displayName = "Files", allowedDependencies = {"identity", "shared"})
package kz.optibuy.files;

import org.springframework.modulith.ApplicationModule;
