package io.github.aachar0.inventoryapi.domain;

/**
 * The kinds of user. ADMIN manages the catalogue; STAFF can read and record stock movements.
 * SERVICE is for another program (the online shop): it can only use the /api/sync endpoints.
 */
public enum Role {
    ADMIN,
    STAFF,
    SERVICE
}
