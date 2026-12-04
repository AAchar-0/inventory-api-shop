package io.github.aachar0.inventoryapi.service;

import io.github.aachar0.inventoryapi.domain.Product;
import io.github.aachar0.inventoryapi.domain.StockMovement;
import io.github.aachar0.inventoryapi.dto.PageResponse;
import io.github.aachar0.inventoryapi.dto.StockDtos.SkuMovementRequest;
import io.github.aachar0.inventoryapi.dto.StockDtos.StockMovementRequest;
import io.github.aachar0.inventoryapi.dto.StockDtos.StockMovementResponse;
import io.github.aachar0.inventoryapi.exception.ApiExceptions.ConflictException;
import io.github.aachar0.inventoryapi.exception.ApiExceptions.InsufficientStockException;
import io.github.aachar0.inventoryapi.exception.ApiExceptions.NotFoundException;
import io.github.aachar0.inventoryapi.repository.ProductRepository;
import io.github.aachar0.inventoryapi.repository.StockMovementRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** The heart of the app: changing stock safely. */
@Service
public class StockService {

    private final ProductRepository products;
    private final StockMovementRepository movements;

    public StockService(ProductRepository products, StockMovementRepository movements) {
        this.products = products;
        this.movements = movements;
    }

    /**
     * One transaction = all-or-nothing. We lock the product row, compute the new quantity, update the
     * product and insert the movement. If anything throws, the database rolls everything back.
     */
    @Transactional
    public StockMovementResponse record(Long productId, StockMovementRequest request, String username) {
        Product product = products.findWithLockById(productId)
                .orElseThrow(() -> new NotFoundException("Product " + productId + " not found"));

        // The same reference is applied only once: a caller that did not get our answer can safely send the request again.
        String reference = request.reference() == null || request.reference().isBlank() ? null : request.reference();
        if (reference != null) {
            Optional<StockMovement> already = movements.findByReference(reference);
            if (already.isPresent()) {
                StockMovement m = already.get();
                if (!m.getProduct().getId().equals(productId) || m.getMovementType() != request.type() || m.getQuantity() != request.quantity()) {
                    throw new ConflictException("This reference was already used for a different movement");
                }
                return StockMovementResponse.from(m);
            }
        }

        int newQuantity;
        try {
            newQuantity = request.type().apply(product.getQuantity(), request.quantity());
        } catch (ArithmeticException overflow) {
            throw new ConflictException("Quantity is too large");
        }
        if (newQuantity < 0) {
            throw new InsufficientStockException(product.getSku(), product.getQuantity(), request.quantity());
        }

        product.setQuantity(newQuantity); // saved automatically when the transaction commits (dirty checking)
        StockMovement movement = new StockMovement(
                product, request.type(), request.quantity(), request.note(), username, newQuantity);
        movement.setReference(reference);
        return StockMovementResponse.from(movements.save(movement));
    }

    /** The same as record, for a caller that knows the product by its SKU (the online shop). */
    @Transactional
    public StockMovementResponse recordBySku(SkuMovementRequest request, String username) {
        Product product = products.findBySku(request.sku())
                .orElseThrow(() -> new NotFoundException("No product with SKU " + request.sku()));
        return record(product.getId(),
                new StockMovementRequest(request.type(), request.quantity(), request.note(), request.reference()), username);
    }

    @Transactional(readOnly = true)
    public PageResponse<StockMovementResponse> history(Long productId, int page, int size) {
        if (!products.existsById(productId)) {
            throw new NotFoundException("Product " + productId + " not found");
        }
        int safeSize = Math.min(Math.max(size, 1), 100);
        return PageResponse.of(
                movements.findByProductIdOrderByCreatedAtDescIdDesc(productId, PageRequest.of(Math.max(page, 0), safeSize))
                        .map(StockMovementResponse::from));
    }
}
