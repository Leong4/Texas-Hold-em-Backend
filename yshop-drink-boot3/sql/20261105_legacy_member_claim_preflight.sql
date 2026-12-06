-- Read-only aggregate preflight for a separately approved disposable MySQL copy.
-- Do not run against a candidate/production database as part of T1.
-- Any nonzero conflict count blocks the unique-index exercise; never merge or clean rows here.

SELECT 'duplicate_mobile_groups' AS check_name, COUNT(*) AS blocking_count
FROM (
    SELECT mobile
    FROM yshop_user
    WHERE mobile IS NOT NULL
    GROUP BY mobile
    HAVING COUNT(*) > 1
) AS conflicts
UNION ALL
SELECT 'blank_mobile_rows', COUNT(*)
FROM yshop_user
WHERE mobile IS NOT NULL AND TRIM(mobile) = ''
UNION ALL
SELECT 'duplicate_routine_openid_groups', COUNT(*)
FROM (
    SELECT routine_openid
    FROM yshop_user
    WHERE routine_openid IS NOT NULL
    GROUP BY routine_openid
    HAVING COUNT(*) > 1
) AS conflicts
UNION ALL
SELECT 'blank_routine_openid_rows', COUNT(*)
FROM yshop_user
WHERE routine_openid IS NOT NULL AND TRIM(routine_openid) = ''
UNION ALL
SELECT 'mobile_unique_single_column_index_missing',
       IF(EXISTS (
           SELECT 1
           FROM information_schema.statistics
           WHERE table_schema = DATABASE()
             AND table_name = 'yshop_user'
             AND non_unique = 0
           GROUP BY index_name
           HAVING COUNT(*) = 1 AND MAX(column_name = 'mobile') = 1
       ), 0, 1)
UNION ALL
SELECT 'h5_rows_requiring_explicit_source_mapping', COUNT(*)
FROM yshop_user
WHERE login_type = 'h5';

-- The final row is informational for a manual mapping review. login_type is not
-- import qualification; every imported row must receive explicit legacy_* metadata.
