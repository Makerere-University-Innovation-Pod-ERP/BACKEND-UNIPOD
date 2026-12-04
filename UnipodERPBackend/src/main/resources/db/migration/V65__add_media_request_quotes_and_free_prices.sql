ALTER TABLE price_list_items
    DROP CONSTRAINT ck_price_list_items_price,
    ADD CONSTRAINT ck_price_list_items_price CHECK (price_ugx >= 0);

ALTER TABLE media_requests
    ADD COLUMN price_list_item_id UUID REFERENCES price_list_items (id) ON DELETE RESTRICT,
    ADD COLUMN quoted_price_ugx BIGINT,
    ADD COLUMN invoice_id UUID REFERENCES invoices (id) ON DELETE RESTRICT,
    ADD COLUMN payment_exempt BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT ck_media_request_quoted_price CHECK (quoted_price_ugx IS NULL OR quoted_price_ugx >= 0),
    ADD CONSTRAINT ck_media_request_payment_exemption CHECK (
        NOT payment_exempt OR (quoted_price_ugx IS NOT NULL AND quoted_price_ugx = 0)
    );
