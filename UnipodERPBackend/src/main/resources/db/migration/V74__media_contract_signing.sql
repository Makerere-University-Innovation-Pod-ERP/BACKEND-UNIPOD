-- V74__media_contract_signing.sql
CREATE TABLE media_contract_documents (
    id UUID NOT NULL,
    contract_id UUID NOT NULL,
    name VARCHAR(255) NOT NULL,
    original_filename VARCHAR(255),
    content_type VARCHAR(255),
    file_size BIGINT,
    storage_key VARCHAR(500) NOT NULL,
    uploaded_by VARCHAR(254) NOT NULL,
    uploaded_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT pk_media_contract_documents PRIMARY KEY (id),
    CONSTRAINT fk_media_contract_documents_contract
        FOREIGN KEY (contract_id) REFERENCES media_contracts (id) ON DELETE CASCADE,
    CONSTRAINT ck_media_contract_documents_file_size CHECK (file_size IS NULL OR file_size >= 0),
    CONSTRAINT ck_media_contract_documents_name CHECK (length(btrim(name)) > 0)
);

CREATE INDEX ix_media_contract_documents_contract_id ON media_contract_documents (contract_id);

-- Legacy ids pointed at the old documents table and have no row in the new table.
UPDATE media_contracts
SET signed_contract_doc_id = NULL
WHERE signed_contract_doc_id IS NOT NULL;

ALTER TABLE media_contracts
    DROP CONSTRAINT fk_media_contracts_signed_document,
    ADD CONSTRAINT fk_media_contracts_signed_document
        FOREIGN KEY (signed_contract_doc_id) REFERENCES media_contract_documents (id),
    ADD COLUMN signed_by VARCHAR(254),
    ADD COLUMN signed_at TIMESTAMPTZ;

UPDATE media_contracts
SET signed_by = NULL, signed_at = NULL
WHERE signed_contract_doc_id IS NULL;
