-- Phase 7: make keyword search match identifiers inside dotted/underscored code.
-- The default text parser reads "Owner.addPet" or "this.name" as one host/file-like token, so searching "owner"
-- would miss it. Treat '.', '_' and '/' as word breaks before building the tsvector.
DROP INDEX IF EXISTS chunks_tsv_idx;
ALTER TABLE chunks DROP COLUMN tsv;
ALTER TABLE chunks ADD COLUMN tsv tsvector GENERATED ALWAYS AS (
    to_tsvector('simple', translate(coalesce(symbol_name, '') || ' ' || content, '._/', '   '))
) STORED;
CREATE INDEX chunks_tsv_idx ON chunks USING gin (tsv);
