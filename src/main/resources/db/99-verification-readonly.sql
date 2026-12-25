-- Read only (PostgreSQL). Run after each stage. Safe to execute any time.
SELECT message_id,message_type,processing_status FROM FC_message_inbox_tbl;
SELECT reference_id,order_type_code,dist_acc_id,security_id,trade_date,status FROM FC_inbound_orders_master_tbl ORDER BY received_at,reference_id;
SELECT reference_id,status,status_at,remarks FROM FC_order_status_history_tbl ORDER BY status_at,history_id;
SELECT security_id,nav_date,nav_value FROM FC_nav_tbl ORDER BY nav_date,security_id;
SELECT reference_id,order_type_code,nav,units,amount,confirmed_at FROM FC_confirmed_orders_master_tbl ORDER BY reference_id;
SELECT * FROM FC_confirmed_orders_exchange_child_tbl;
SELECT dist_acc_id,security_id,current_units FROM FC_position_master_tbl ORDER BY dist_acc_id,security_id;
SELECT * FROM FC_position_daily_position_tbl ORDER BY business_date,security_id;
SELECT * FROM FC_recon_result_tbl ORDER BY business_date,security_id;
SELECT outbox_id,message_type,delivery_status,payload FROM FC_message_outbox_tbl ORDER BY created_at;
