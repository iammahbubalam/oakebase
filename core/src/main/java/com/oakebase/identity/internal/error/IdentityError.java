package com.oakebase.identity.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/**
 * Everything this module can refuse, in one file.
 *
 * <p>Not published in {@code api}: no module may import {@code identity} at all, and HTTP clients
 * are the only readers of these codes.
 */
public enum IdentityError implements ErrorCode {

    /**
     * <strong>One code for every way a sign-in can fail</strong> — no such username, wrong password,
     * account disabled, account locked. Separate codes would let anyone with a login form ask this
     * system which usernames exist, and then which of those are locked. That is a free reconnaissance
     * tool, and it is worth more to an attacker than the small convenience of a precise message.
     *
     * <p>The real reason is not lost: it goes to the audit log, where an administrator can see that
     * a particular account is locked and tell the person so.
     */
    PASSWORD_TOO_WEAK("IDENTITY.PASSWORD_TOO_WEAK", Problem.UNPROCESSABLE,
            "The new password breaks the password policy: at least 8 characters, at most 72 bytes, not the username, "
                    + "not one repeated character, not a plain run such as 12345678, and not one of the most commonly "
                    + "used passwords. The message names the rule that was broken."),
    INVALID_CREDENTIALS("IDENTITY.INVALID_CREDENTIALS", Problem.UNAUTHENTICATED,
            "The username or password is incorrect, or the account cannot sign in. Repeated failures lock the account temporarily."),

    /**
     * Likewise one code for every way a refresh can fail — unknown, expired, already used, or
     * presented from a different device. Telling them apart would let someone holding a stolen
     * token learn whether it was ever real, and whether the theft has been noticed.
     */
    INVALID_SESSION("IDENTITY.INVALID_SESSION", Problem.UNAUTHENTICATED,
            "This session is no longer valid. Sign in again. Reusing an old refresh token, or presenting one from a different device, ends every session in that chain."),

    DEVICE_ID_REQUIRED("IDENTITY.DEVICE_ID_REQUIRED", Problem.VALIDATION,
            "An X-Device-Id header is required. Generate a stable random identifier once per installation and send it on every sign-in and refresh."),

    SESSION_NOT_FOUND("IDENTITY.SESSION_NOT_FOUND", Problem.NOT_FOUND,
            "No such active session for this account."),

    // ------------------------------------------------------------ roles

    ROLE_NOT_FOUND("IDENTITY.ROLE_NOT_FOUND", Problem.NOT_FOUND,
            "No role exists with that id."),

    ROLE_CODE_TAKEN("IDENTITY.ROLE_CODE_TAKEN", Problem.CONFLICT,
            "Another role already uses this code. Role codes are unique and cannot be changed once set."),

    ROLE_CODE_RESERVED("IDENTITY.ROLE_CODE_RESERVED", Problem.CONFLICT,
            "This code is reserved for a system role and cannot be used for an organization-scoped one."),

    ROLE_IS_SYSTEM("IDENTITY.ROLE_IS_SYSTEM", Problem.CONFLICT,
            "This is a system role. It can be assigned but never edited, archived or deleted — otherwise SUPER_ADMIN would be one careless update away from harmless."),

    /** A guard for everyone, found by the audit of core plan 38: a request must not lock out its own sender. */
    CANNOT_DISABLE_SELF("IDENTITY.CANNOT_DISABLE_SELF", Problem.FORBIDDEN,
            "You cannot disable your own account. If it was the only super admin the platform would be left without its owner, and only a database edit could undo it; another administrator can do it for you, which puts their name in the audit log."),

    /** The owner's rule (2026-10-20): the platform is never left without its owner by a request. */
    SUPER_ADMIN_ROLE_PERMANENT("IDENTITY.SUPER_ADMIN_ROLE_PERMANENT", Problem.CONFLICT,
            "The SUPER_ADMIN role cannot be withdrawn from anyone through the API - not from another super admin, and not by a super admin from himself. One request, or one stolen session, must never leave the platform without its owner; taking the power away is a deliberate act on the database."),

    ROLE_EMPTY("IDENTITY.ROLE_EMPTY", Problem.VALIDATION,
            "A role must grant at least one permission. A role granting nothing cannot be assigned to anyone."),

    PERMISSION_UNKNOWN("IDENTITY.PERMISSION_UNKNOWN", Problem.VALIDATION,
            "One or more permission codes are not declared by any module, or are no longer in use. See the permission catalog for the current list."),

    ROLE_IN_USE("IDENTITY.ROLE_IN_USE", Problem.CONFLICT,
            "The role is still assigned to at least one user. Revoke those assignments before archiving it."),

    // ------------------------------------------------------------ privilege escalation (§8)

    /** R2 — the subset rule. */
    ROLE_EXCEEDS_YOUR_PERMISSIONS("IDENTITY.ROLE_EXCEEDS_YOUR_PERMISSIONS", Problem.FORBIDDEN,
            "You cannot create or edit a role granting permissions you do not hold yourself. Without this rule, anyone who can manage roles could build one granting everything and assign it."),

    /** R3 — no self-assignment. */
    CANNOT_ASSIGN_TO_SELF("IDENTITY.CANNOT_ASSIGN_TO_SELF", Problem.FORBIDDEN,
            "You cannot assign a role to your own account. Ask another administrator; the request is then visible in the audit log as their action."),

    /** R4 — administration is not delegable. */
    IDENTITY_PERMISSIONS_RESTRICTED("IDENTITY.PERMISSIONS_RESTRICTED", Problem.FORBIDDEN,
            "Only a super admin may create or grant a role carrying IDENTITY permissions. Otherwise an administrator could build a role that hands out administration."),

    // ------------------------------------------------------------ assignments

    ACCOUNT_NOT_FOUND("IDENTITY.ACCOUNT_NOT_FOUND", Problem.NOT_FOUND,
            "No account exists with that id."),

    USERNAME_TAKEN("IDENTITY.USERNAME_TAKEN", Problem.CONFLICT,
            "That username is already in use. Usernames are unique and cannot be changed once set, because they appear in audit entries."),

    ASSIGNMENT_NOT_FOUND("IDENTITY.ASSIGNMENT_NOT_FOUND", Problem.NOT_FOUND,
            "No such role assignment."),

    ASSIGNMENT_EXISTS("IDENTITY.ASSIGNMENT_EXISTS", Problem.CONFLICT,
            "This account already holds this role in this scope."),

    SCOPE_NOT_FOUND("IDENTITY.SCOPE_NOT_FOUND", Problem.VALIDATION,
            "No active organization, org unit or location exists with that id. A grant over a scope that does not exist would silently match nothing.");

    private final String code;
    private final Problem problem;
    private final String description;

    IdentityError(String code, Problem problem, String description) {
        this.code = code;
        this.problem = problem;
        this.description = description;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public Problem problem() {
        return problem;
    }

    @Override
    public String description() {
        return description;
    }
}
