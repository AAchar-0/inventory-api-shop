package io.github.aachar0.inventoryapi.dto;

import io.github.aachar0.inventoryapi.domain.MovementType;
import io.github.aachar0.inventoryapi.domain.StockMovement;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class StockDtos {

    private StockDtos() {
    }

    /** reference is optional: when it is sent, the same reference is applied only once, so a retry cannot change stock twice. */
    public record StockMovementRequest(
            @NotNull MovementType type,
            @Min(value = 1, message = "must be at least 1") int quantity,
            @Size(max = 255) String note,
            @Size(max = 80) @Pattern(regexp = "^[A-Za-z0-9_.:-]*$", message = "only letters, digits, dot, dash, colon and underscore")
            String reference) {

        public StockMovementRequest(MovementType type, int quantity, String note) {
            this(type, quantity, note, null);
        }
    }

    /** Used by the online shop: the product is named by its SKU, and the reference is required. */
    public record SkuMovementRequest(
            @NotBlank @Size(max = 40) String sku,
            @NotNull MovementType type,
            @Min(value = 1, message = "must be at least 1") int quantity,
            @Size(max = 255) String note,
            @NotBlank @Size(max = 80) @Pattern(regexp = "^[A-Za-z0-9_.:-]+$", message = "only letters, digits, dot, dash, colon and underscore")
            String reference) {
    }

    /** One product whose stock (or details) changed. */
    public record StockChange(String sku, int quantity, Instant updatedAt) {
    }

    /** The stock of one product right now, for the shop's check before it takes a payment. */
    public record StockLevel(String sku, int quantity) {
    }

    /** One product as the shop lists it in its code drop-down: the code, name, description and stock. */
    public record CatalogItem(String sku, String name, String description, int quantity) {
    }

    /** A page of the product list. "more" is true when another page follows. */
    public record CatalogResponse(java.util.List<CatalogItem> items, boolean more) {
    }

    /** A page of changes. Send "next" back as "after" to get the following page; when items is empty, nothing is new. */
    public record ChangesResponse(java.util.List<StockChange> items, String next) {
    }

    public record StockMovementResponse(
            Long id, Long productId, MovementType type, int quantity, String note,
            String createdBy, int resultingQuantity, String reference, Instant createdAt) {

        public static StockMovementResponse from(StockMovement m) {
            return new StockMovementResponse(
                    m.getId(), m.getProduct().getId(), m.getMovementType(), m.getQuantity(), m.getNote(),
                    m.getCreatedBy(), m.getResultingQuantity(), m.getReference(), m.getCreatedAt());
        }
    }
}
