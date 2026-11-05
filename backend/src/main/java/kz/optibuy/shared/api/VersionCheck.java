package kz.optibuy.shared.api;

/**
 * Compares the {@code version} a client sent with the version of the object it wants to change.
 * <p>
 * {@code @Version} alone does not do this: the server loads the current row, so without this check a
 * client still working from an old copy overwrites what others saved, and no conflict ever appears.
 * <p>
 * This check does not replace {@code @Version} either. Two requests can both pass it and only then
 * write, and only the database can stop the second one. So call it in the transaction that writes, with
 * the version of the entity loaded in that transaction, and write that same managed entity: then a race
 * ends in {@code OptimisticLockingFailureException}, which also answers {@code 409}.
 */
public final class VersionCheck {

    private VersionCheck() {
    }

    /**
     * Any difference is a conflict. A version ahead of the current one cannot be a real copy, so
     * nothing can be safely applied either.
     *
     * @throws ApiException 409 {@code CONCURRENT_MODIFICATION}
     */
    public static void require(long clientVersion, long currentVersion) {
        if (clientVersion != currentVersion) {
            throw ApiException.conflict(ErrorCodes.CONCURRENT_MODIFICATION,
                    "Stale version " + clientVersion + ", the current one is " + currentVersion);
        }
    }
}
