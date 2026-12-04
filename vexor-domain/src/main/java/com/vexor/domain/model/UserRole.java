package com.vexor.domain.model;

public enum UserRole {
    ADMIN,
    SECURITY_REVIEWER,
    DEVELOPER;

    public String asAuthority() {
        return "ROLE_" + name();
    }
}
