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
 * Implemented so far (D-32): product pictures. {@code POST /api/organizations/{id}/files} (purpose {@code PRODUCT_IMAGE}
 * only, type judged by the first bytes, up to 2 MB) and {@code GET /api/files/{id}/content}. The bytes live behind
 * {@code storage.BlobStore}: {@code optibuy.files.store=s3} (MinIO) or {@code db} (table {@code stored_file_blob}).
 * The public API of the module is {@link kz.optibuy.files.ProductImages}, used by {@code catalog}. The other purposes,
 * download by signed link and {@code FileAccessPolicy} are not implemented. See
 * {@code docs/architecture/backend-plan.md} (section 3.2) and {@code docs/api/}.
 */
@ApplicationModule(displayName = "Files", allowedDependencies = {"identity", "shared"})
package kz.optibuy.files;

import org.springframework.modulith.ApplicationModule;
