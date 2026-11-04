-- One sorted text line per schema object in "public", without the migration tool's own tables.
-- Used by FlywayMigrationTests, and by hand with psql -At to produce schema-baseline-v002.txt.
SELECT line FROM (
    SELECT 'table ' || c.relname AS line
    FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p')
    UNION ALL
    SELECT 'column ' || c.relname || '.' || a.attname || ' #' || a.attnum || ' ' || format_type(a.atttypid, a.atttypmod)
        || CASE WHEN a.attnotnull THEN ' not null' ELSE ' null' END
        || COALESCE(' default ' || pg_get_expr(d.adbin, d.adrelid), '')
    FROM pg_attribute a
    JOIN pg_class c ON c.oid = a.attrelid
    JOIN pg_namespace n ON n.oid = c.relnamespace
    LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
    WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p') AND a.attnum > 0 AND NOT a.attisdropped
    UNION ALL
    SELECT 'constraint ' || c.relname || '.' || con.conname || ' ' || pg_get_constraintdef(con.oid)
    FROM pg_constraint con
    JOIN pg_class c ON c.oid = con.conrelid
    JOIN pg_namespace n ON n.oid = c.relnamespace
    -- not-null constraints have catalog rows since PostgreSQL 18; the column lines above cover them
    WHERE n.nspname = 'public' AND con.contype <> 'n'
    UNION ALL
    SELECT 'index ' || i.indexname || ' ' || i.indexdef
    FROM pg_indexes i
    WHERE i.schemaname = 'public'
) objects
WHERE line !~ '(databasechangelog|flyway_schema_history)'
ORDER BY line COLLATE "C";
