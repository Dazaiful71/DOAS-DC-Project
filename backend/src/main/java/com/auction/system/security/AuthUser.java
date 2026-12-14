package com.auction.system.security;

import com.auction.system.domain.Role;

import java.util.UUID;

/** The authenticated caller, taken from a verified JWT. Never from the request body. */
public record AuthUser(UUID id, String username, Role role) {
    public boolean isAdmin() { return role == Role.ADMIN; }
}
