package io.github.aachar0.inventoryapi.web;

import io.github.aachar0.inventoryapi.dto.StockDtos.CatalogResponse;
import io.github.aachar0.inventoryapi.dto.StockDtos.ChangesResponse;
import io.github.aachar0.inventoryapi.dto.StockDtos.SkuMovementRequest;
import io.github.aachar0.inventoryapi.dto.StockDtos.StockLevel;
import io.github.aachar0.inventoryapi.dto.StockDtos.StockMovementResponse;
import io.github.aachar0.inventoryapi.service.ProductService;
import io.github.aachar0.inventoryapi.service.StockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The two doors the online shop uses. The shop's account (role SERVICE) can reach ONLY these.
 *  - POST /api/sync/movements : the shop sold (or got back) stock. The reference makes a repeat harmless.
 *  - GET  /api/sync/changes   : what changed since the last time? The shop copies the new stock numbers.
 *  - GET  /api/sync/stock/{sku}: how many are in stock right now? The shop asks this before it takes a payment.
 *  - GET  /api/sync/catalog   : the list of codes, names, descriptions and stock, for the shop's code drop-down.
 * The inventory never calls the shop, so the shop needs no public door for it.
 */
@RestController
@RequestMapping("/api/sync")
@Tag(name = "Shop sync")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasAnyRole('ADMIN','SERVICE')")
public class ShopSyncController {

    private final StockService stock;
    private final ProductService products;

    public ShopSyncController(StockService stock, ProductService products) {
        this.stock = stock;
        this.products = products;
    }

    @Operation(summary = "Record stock by SKU. The same reference is applied only once")
    @PostMapping("/movements")
    public ResponseEntity<StockMovementResponse> movement(
            @Valid @RequestBody SkuMovementRequest request, Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED).body(stock.recordBySku(request, authentication.getName()));
    }

    @Operation(summary = "Products whose stock changed after a cursor, oldest first (up to 200 per page)")
    @GetMapping("/changes")
    public ChangesResponse changes(
            @RequestParam(defaultValue = "") String after,
            @RequestParam(defaultValue = "100") int size) {
        return products.changesSince(after, size);
    }

    @Operation(summary = "Every product's code, name, description and stock, a page at a time (up to 200)")
    @GetMapping("/catalog")
    public CatalogResponse catalog(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "200") int size) {
        return products.catalog(page, size);
    }

    @Operation(summary = "Stock of one product by SKU, right now")
    @GetMapping("/stock/{sku}")
    public StockLevel stock(@PathVariable String sku) {
        return products.levelOf(sku);
    }
}
