-- V3: what the online shop needs.
-- reference: a key chosen by the caller (for example "a2a-ORDER123"). The same key can be used only once, so a repeated
-- request cannot change stock twice. Many rows may have no reference (a NULL is not equal to another NULL).
ALTER TABLE stock_movements ADD COLUMN reference VARCHAR(80);
CREATE UNIQUE INDEX uq_movements_reference ON stock_movements (reference);

-- "What changed since...?" reads products in the order of their last change.
CREATE INDEX idx_products_updated ON products (updated_at, id);
