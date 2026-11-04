-- One sorted text line per schema object in "public", without the migration tool's own tables.
-- Used by FlywayMigrationTests. schema-baseline-v002.txt is its output on a database that Liquibase
-- created from changesets 001 and 002: psql -At -v ON_ERROR_STOP=1 < schema-catalog.sql
-- Owners and privileges are left out on purpose: they depend on the role that ran the migrations.
SELECT line FROM (
    SELECT 'relation ' || c.relname || ' kind=' || c.relkind::text || ' persistence=' || c.relpersistence::text
        || ' rls=' || c.relrowsecurity::text AS line
    FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p', 'v', 'm', 'S', 'f')
    UNION ALL
    SELECT 'column ' || c.relname || '.' || a.attname || ' #' || a.attnum || ' ' || format_type(a.atttypid, a.atttypmod)
        || CASE WHEN a.attnotnull THEN ' not null' ELSE ' null' END
        || COALESCE(' default ' || pg_get_expr(d.adbin, d.adrelid), '')
        || CASE WHEN a.attidentity <> '' THEN ' identity=' || a.attidentity::text ELSE '' END
        || CASE WHEN a.attgenerated <> '' THEN ' generated=' || a.attgenerated::text ELSE '' END
        || COALESCE(' collate ' || coll.collname, '')
    FROM pg_attribute a
    JOIN pg_class c ON c.oid = a.attrelid
    JOIN pg_namespace n ON n.oid = c.relnamespace
    JOIN pg_type t ON t.oid = a.atttypid
    LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
    LEFT JOIN pg_collation coll ON coll.oid = a.attcollation AND a.attcollation <> t.typcollation
    WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p', 'v', 'm', 'f') AND a.attnum > 0 AND NOT a.attisdropped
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
    UNION ALL
    SELECT 'view ' || v.viewname || ' ' || v.definition
    FROM pg_views v
    WHERE v.schemaname = 'public'
    UNION ALL
    SELECT 'trigger ' || c.relname || '.' || tr.tgname || ' ' || pg_get_triggerdef(tr.oid)
    FROM pg_trigger tr
    JOIN pg_class c ON c.oid = tr.tgrelid
    JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public' AND NOT tr.tgisinternal
    UNION ALL
    SELECT 'function ' || p.proname || '(' || pg_get_function_identity_arguments(p.oid) || ')'
    FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
    WHERE n.nspname = 'public'
    UNION ALL
    SELECT 'type ' || ty.typname || ' kind=' || ty.typtype::text
    FROM pg_type ty
    JOIN pg_namespace n ON n.oid = ty.typnamespace
    LEFT JOIN pg_class c ON c.oid = ty.typrelid
    WHERE n.nspname = 'public' AND ty.typtype IN ('e', 'd', 'r', 'c') AND (c.oid IS NULL OR c.relkind = 'c')
    UNION ALL
    SELECT 'policy ' || pol.tablename || '.' || pol.policyname || ' ' || pol.cmd
    FROM pg_policies pol
    WHERE pol.schemaname = 'public'
) objects
WHERE line !~ '(databasechangelog|flyway_schema_history)'
ORDER BY line COLLATE "C";
