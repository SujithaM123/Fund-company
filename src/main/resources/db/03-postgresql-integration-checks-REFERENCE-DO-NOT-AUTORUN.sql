-- FILE 3 of 3: POSTGRESQL INTEGRATION CHECKS
-- Run after files 1 and 2. No destructive migration, no duplicate seed inserts.
-- Final identifiers and MESSAGE_ID VARCHAR(60) are already in files 1 and 2.
-- If migrating an EXISTING PostgreSQL database with old IDs, do not run the seed again:
-- export/backup and prepare a separate FK-aware migration for its actual state.

BEGIN;
DO $$
DECLARE
    tables_count INTEGER;
    securities_count INTEGER;
    account_count INTEGER;
    orders_count INTEGER;
    bad_ids INTEGER;
    bad_refs INTEGER;
    bad_lengths INTEGER;
BEGIN
    SELECT COUNT(*) INTO tables_count FROM information_schema.tables
      WHERE table_schema=current_schema() AND table_type='BASE TABLE' AND table_name LIKE 'fc\_%' ESCAPE '\';
    IF tables_count <> 20 THEN RAISE EXCEPTION 'Expected 20 FC tables, found %',tables_count; END IF;
    SELECT COUNT(*) INTO securities_count FROM fc_security_tbl;
    IF securities_count <> 8 THEN RAISE EXCEPTION 'Expected 8 securities, found %',securities_count; END IF;
    SELECT COUNT(*) INTO account_count FROM fc_distributor_account_tbl
      WHERE dist_acc_id='ACC0811' AND dist_acc_name='Beta Securities 811'
        AND dist_acc_no='1234567904' AND ocode='FND003' AND is_active=1;
    IF account_count <> 1 THEN RAISE EXCEPTION 'ACC0811 not found with agreed values'; END IF;
    SELECT COUNT(*) INTO orders_count FROM fc_inbound_orders_master_tbl;
    IF orders_count <> 6 THEN RAISE EXCEPTION 'Expected 6 sample orders, found %',orders_count; END IF;
    SELECT COUNT(*) INTO bad_ids FROM fc_security_tbl
      WHERE security_id NOT IN ('US0000000010','US0000000028','US0000000036',
          'US0000000044','US0000000051','US0000000069','US0000000077','US0000000085');
    IF bad_ids <> 0 THEN RAISE EXCEPTION 'Unexpected security identifiers'; END IF;
    SELECT COUNT(*) INTO bad_refs FROM fc_inbound_orders_master_tbl
      WHERE reference_id NOT IN ('20261221000000001','20261221000000002',
         '20261221000000003','20261221000000004','20261221000000005','20261221000000006');
    IF bad_refs <> 0 THEN RAISE EXCEPTION 'Unexpected order references'; END IF;
    SELECT COUNT(*) INTO bad_lengths FROM information_schema.columns
      WHERE table_schema=current_schema()
        AND table_name IN ('fc_message_inbox_tbl','fc_inbound_orders_master_tbl',
            'fc_inbound_fundlink_position_tbl')
        AND column_name='message_id' AND character_maximum_length=60;
    IF bad_lengths <> 3 THEN RAISE EXCEPTION 'MESSAGE_ID must be VARCHAR(60) in all 3 tables'; END IF;
    RAISE NOTICE 'Fund Company verification passed: 20 tables, 8 securities, ACC0811, 6 orders, MESSAGE_ID length 60.';
END $$;
COMMIT;

-- Inspection queries: results remain empty for app-generated business tables by design.
SELECT current_database() AS database_name, current_schema() AS schema_name;
SELECT table_name FROM information_schema.tables WHERE table_schema=current_schema()
  AND table_type='BASE TABLE' AND table_name LIKE 'fc\_%' ESCAPE '\' ORDER BY table_name;
SELECT security_id,security_description FROM fc_security_tbl ORDER BY security_id;
SELECT dist_acc_id,dist_acc_name,dist_acc_no,ocode FROM fc_distributor_account_tbl ORDER BY dist_acc_id;
SELECT reference_id,order_type_code,status FROM fc_inbound_orders_master_tbl ORDER BY reference_id;
SELECT message_type,COUNT(*) AS message_count FROM fc_message_inbox_tbl GROUP BY message_type ORDER BY message_type;
SELECT table_name,character_maximum_length FROM information_schema.columns
 WHERE table_schema=current_schema() AND column_name='message_id'
 AND table_name IN ('fc_message_inbox_tbl','fc_inbound_orders_master_tbl','fc_inbound_fundlink_position_tbl')
 ORDER BY table_name;
