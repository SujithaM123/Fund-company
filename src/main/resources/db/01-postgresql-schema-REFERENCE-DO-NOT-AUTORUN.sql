-- FILE 1 of 3: FINAL POSTGRESQL SCHEMA
-- Do not execute against an existing Fund Company schema without reviewing collisions.
BEGIN;

-- PostgreSQL 18 / pgAdmin Query Tool. Run ONCE in the intended EMPTY database/schema.
-- All 20 tables have FC_ prefix; _TBL suffix retained for consistency.
-- All statements run in one transaction; existing tables are NOT dropped.

-- Fund Company Simulator PostgreSQL schema, 20 tables; final agreed identifiers in seed script.

CREATE TABLE FC_currency_tbl(currency_code VARCHAR(3) PRIMARY KEY,currency_name VARCHAR(50) NOT NULL);

CREATE TABLE FC_fund_family_tbl(fund_family_id VARCHAR(20) PRIMARY KEY,fund_family_name VARCHAR(100) NOT NULL,is_active SMALLINT DEFAULT 1 NOT NULL);

CREATE TABLE FC_security_tbl(security_id VARCHAR(20) PRIMARY KEY,security_description VARCHAR(200) NOT NULL,fund_family_id VARCHAR(20) NOT NULL REFERENCES FC_fund_family_tbl(fund_family_id),currency_code VARCHAR(3) REFERENCES FC_currency_tbl(currency_code),minimum_investment NUMERIC(20,4) DEFAULT 0 NOT NULL CHECK(minimum_investment>=0),is_active SMALLINT DEFAULT 1 NOT NULL);

CREATE TABLE FC_distributor_account_tbl(dist_acc_id VARCHAR(30) PRIMARY KEY,dist_acc_name VARCHAR(100) NOT NULL,dist_acc_no VARCHAR(30) NOT NULL,ocode VARCHAR(30),is_active SMALLINT DEFAULT 1 NOT NULL,UNIQUE(dist_acc_no));

CREATE TABLE FC_order_typ_tbl(order_type_code VARCHAR(3) PRIMARY KEY,order_type_name VARCHAR(50) NOT NULL UNIQUE);

CREATE TABLE FC_message_inbox_tbl(message_id VARCHAR(60) PRIMARY KEY,message_type VARCHAR(30) NOT NULL,received_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL,processing_status VARCHAR(20) DEFAULT 'RECEIVED' NOT NULL);

CREATE TABLE FC_inbound_orders_master_tbl(reference_id VARCHAR(30) PRIMARY KEY,message_id VARCHAR(60) NOT NULL REFERENCES FC_message_inbox_tbl(message_id),batch_id VARCHAR(30) NOT NULL,order_type_code VARCHAR(3) NOT NULL REFERENCES FC_order_typ_tbl(order_type_code),dist_acc_id VARCHAR(30) NOT NULL REFERENCES FC_distributor_account_tbl(dist_acc_id),security_id VARCHAR(20) NOT NULL REFERENCES FC_security_tbl(security_id),trade_date DATE NOT NULL,received_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL,status VARCHAR(30) DEFAULT 'RECEIVED' NOT NULL);

CREATE TABLE FC_inbound_orders_amount_child_tbl(reference_id VARCHAR(30) PRIMARY KEY REFERENCES FC_inbound_orders_master_tbl(reference_id),amount NUMERIC(20,4) NOT NULL CHECK(amount>0),currency_code VARCHAR(3) NOT NULL REFERENCES FC_currency_tbl(currency_code));

CREATE TABLE FC_inbound_orders_shares_child_tbl(reference_id VARCHAR(30) PRIMARY KEY REFERENCES FC_inbound_orders_master_tbl(reference_id),shares NUMERIC(20,8) NOT NULL CHECK(shares>0));

CREATE TABLE FC_inbound_orders_exchange_child_tbl(reference_id VARCHAR(30) PRIMARY KEY REFERENCES FC_inbound_orders_master_tbl(reference_id),destination_security_id VARCHAR(20) NOT NULL REFERENCES FC_security_tbl(security_id),shares NUMERIC(20,8) NOT NULL CHECK(shares>0));

CREATE TABLE FC_nav_tbl(security_id VARCHAR(20) NOT NULL REFERENCES FC_security_tbl(security_id),nav_date DATE NOT NULL,nav_value NUMERIC(20,6) NOT NULL CHECK(nav_value>0),PRIMARY KEY(security_id,nav_date));

CREATE TABLE FC_position_master_tbl(position_id VARCHAR(30) PRIMARY KEY,dist_acc_id VARCHAR(30) NOT NULL REFERENCES FC_distributor_account_tbl(dist_acc_id),security_id VARCHAR(20) NOT NULL REFERENCES FC_security_tbl(security_id),current_units NUMERIC(20,8) DEFAULT 0 NOT NULL CHECK(current_units>=0),updated_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL,UNIQUE(dist_acc_id,security_id));

CREATE TABLE FC_confirmed_orders_master_tbl(reference_id VARCHAR(30) PRIMARY KEY REFERENCES FC_inbound_orders_master_tbl(reference_id),order_type_code VARCHAR(3) NOT NULL REFERENCES FC_order_typ_tbl(order_type_code),nav NUMERIC(20,6) NOT NULL CHECK(nav>0),units NUMERIC(20,8) NOT NULL CHECK(units>=0),amount NUMERIC(20,4) NOT NULL CHECK(amount>=0),confirmed_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL);

CREATE TABLE FC_confirmed_orders_exchange_child_tbl(reference_id VARCHAR(30) PRIMARY KEY REFERENCES FC_confirmed_orders_master_tbl(reference_id),destination_nav NUMERIC(20,6) NOT NULL CHECK(destination_nav>0),destination_units NUMERIC(20,8) NOT NULL CHECK(destination_units>0));

CREATE TABLE FC_message_outbox_tbl(outbox_id VARCHAR(30) PRIMARY KEY,message_type VARCHAR(30) NOT NULL,payload TEXT NOT NULL,delivery_status VARCHAR(20) DEFAULT 'PENDING' NOT NULL,retry_count INTEGER DEFAULT 0 NOT NULL CHECK(retry_count>=0),created_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL,updated_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL);

CREATE TABLE FC_webhook_config_tbl(config_id VARCHAR(30) PRIMARY KEY,callback_url VARCHAR(500) NOT NULL,is_active SMALLINT DEFAULT 1 NOT NULL,max_retries INTEGER DEFAULT 3 NOT NULL CHECK(max_retries>=0),retry_interval_seconds INTEGER DEFAULT 60 NOT NULL CHECK(retry_interval_seconds>0),timeout_seconds INTEGER DEFAULT 10 NOT NULL CHECK(timeout_seconds>0),secret_ref VARCHAR(200));

CREATE TABLE FC_position_daily_position_tbl(security_id VARCHAR(20) NOT NULL REFERENCES FC_security_tbl(security_id),business_date DATE NOT NULL,opening_units NUMERIC(20,8) DEFAULT 0 NOT NULL CHECK(opening_units>=0),buy_units NUMERIC(20,8) DEFAULT 0 NOT NULL CHECK(buy_units>=0),sell_units NUMERIC(20,8) DEFAULT 0 NOT NULL CHECK(sell_units>=0),closing_units NUMERIC(20,8) NOT NULL,generated_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL,PRIMARY KEY(security_id,business_date),CHECK(closing_units=opening_units+buy_units-sell_units));

CREATE TABLE FC_inbound_fundlink_position_tbl(message_id VARCHAR(60) NOT NULL REFERENCES FC_message_inbox_tbl(message_id),dist_acc_id VARCHAR(30) NOT NULL REFERENCES FC_distributor_account_tbl(dist_acc_id),security_id VARCHAR(20) NOT NULL REFERENCES FC_security_tbl(security_id),business_date DATE NOT NULL,closing_units NUMERIC(20,8) NOT NULL CHECK(closing_units>=0),received_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL,PRIMARY KEY(message_id,dist_acc_id,security_id,business_date));

CREATE TABLE FC_recon_result_tbl(recon_id VARCHAR(30) PRIMARY KEY,security_id VARCHAR(20) NOT NULL REFERENCES FC_security_tbl(security_id),business_date DATE NOT NULL,fundlink_units NUMERIC(20,8) NOT NULL CHECK(fundlink_units>=0),fundcompany_units NUMERIC(20,8) NOT NULL CHECK(fundcompany_units>=0),difference_units NUMERIC(20,8) NOT NULL,recon_status VARCHAR(30) NOT NULL,reconciled_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL);

CREATE TABLE FC_order_status_history_tbl(history_id VARCHAR(30) PRIMARY KEY,reference_id VARCHAR(30) NOT NULL REFERENCES FC_inbound_orders_master_tbl(reference_id),status VARCHAR(30) NOT NULL,status_at TIMESTAMP DEFAULT LOCALTIMESTAMP NOT NULL,remarks VARCHAR(500));

COMMIT;
