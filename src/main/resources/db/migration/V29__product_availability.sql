ALTER TABLE product
    ADD COLUMN IF NOT EXISTS availability VARCHAR(32) NOT NULL DEFAULT 'IN_STOCK';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_product_availability'
          AND conrelid = 'product'::regclass
    ) THEN
        ALTER TABLE product
            ADD CONSTRAINT chk_product_availability
                CHECK (availability IN ('IN_STOCK', 'ON_ORDER', 'OUT_OF_STOCK'));
    END IF;
END $$;
