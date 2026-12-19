package ru.cus.server;

import java.util.UUID;
import org.springframework.http.HttpStatus;

public final class AccessPolicy {
    public enum Role { SECRETARY, CHIEF_JUDGE, ARBITER }
    enum Scope { SECRETARY, CHIEF, MAT, BRACKET, RECOVERY, LIST, AUTHENTICATED }
    private AccessPolicy() {}
    static void authorize(Role role, Scope scope, UUID ownMat, UUID resourceMat) {
        if (role == Role.SECRETARY || (role != null && scope == Scope.AUTHENTICATED)) return;
        if (role == Role.CHIEF_JUDGE && scope != Scope.SECRETARY) return;
        if (role == Role.ARBITER && (scope == Scope.MAT || scope == Scope.BRACKET || scope == Scope.RECOVERY || scope == Scope.LIST)
                && ownMat != null && ownMat.equals(resourceMat)) return;
        throw new ApiException(HttpStatus.FORBIDDEN,"Access denied for this role or mat");
    }
}
