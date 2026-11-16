package kz.optibuy.staff;

/**
 * Service role of a platform employee. The contract also names {@code PLATFORM_ADMIN}, but the
 * database allows only {@code OPERATOR} ({@code ck_staff_member_role}), so it is not here yet.
 */
public enum StaffRole {
    OPERATOR
}
