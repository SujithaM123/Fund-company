package com.dtcc.intern.demo;

import jakarta.persistence.Column;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.metamodel.EntityType;
import org.hibernate.annotations.JdbcTypeCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Read-only check of every mapped column against the real PostgreSQL catalog (information_schema / pg_catalog):
 * type, character length, numeric precision and scale, nullability, no unmapped columns, and that every foreign key
 * column has exactly the type and length of the column it references. Hibernate's own validate does not check
 * lengths, precision or scale. It changes nothing, so it only needs FC_TEST_DB_URL (a disposable database holding
 * the final schema from db/01-postgresql-schema).
 */
@EnabledIfEnvironmentVariable(named = "FC_TEST_DB_URL", matches = ".+")
@SpringBootTest(properties = {
        "spring.datasource.url=${FC_TEST_DB_URL}",
        "spring.datasource.username=${FC_TEST_DB_USER}",
        "spring.datasource.password=${FC_TEST_DB_PASSWORD}"
})
class SchemaMetadataTest {

    @Autowired
    private EntityManagerFactory emf;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void everyMappedColumnMatchesThePostgresCatalog() {
        List<String> problems = new ArrayList<>();
        Set<String> mappedTables = new HashSet<>();
        int checkedColumns = 0;
        for (EntityType<?> entity : emf.getMetamodel().getEntities()) {
            Class<?> type = entity.getJavaType();
            String table = type.getAnnotation(Table.class).name();
            mappedTables.add(table);
            Map<String, Map<String, Object>> db = new HashMap<>();
            for (Map<String, Object> row : jdbc.queryForList("select column_name, data_type, character_maximum_length, numeric_precision, "
                    + "numeric_scale, is_nullable from information_schema.columns where table_schema = 'public' and table_name = ?", table)) {
                db.put((String) row.get("column_name"), row);
            }
            Set<String> mappedColumns = new HashSet<>();
            for (Field field : type.getDeclaredFields()) {
                Column column = field.getAnnotation(Column.class);
                if (column == null) {
                    continue;
                }
                checkedColumns++;
                String where = table + "." + column.name();
                mappedColumns.add(column.name());
                Map<String, Object> row = db.get(column.name());
                if (row == null) {
                    problems.add(where + ": column missing in database");
                    continue;
                }
                String dbType = (String) row.get("data_type");
                Class<?> javaType = field.getType();
                if (javaType == String.class) {
                    if (dbType.equals("character varying")) {
                        if (!Integer.valueOf(column.length()).equals(row.get("character_maximum_length"))) {
                            problems.add(where + ": entity length " + column.length() + " vs database " + row.get("character_maximum_length"));
                        }
                    } else if (!dbType.equals("text")) {
                        problems.add(where + ": String mapped to " + dbType);
                    }
                } else if (javaType == BigDecimal.class) {
                    if (!dbType.equals("numeric") || !Integer.valueOf(column.precision()).equals(row.get("numeric_precision"))
                            || !Integer.valueOf(column.scale()).equals(row.get("numeric_scale"))) {
                        problems.add(where + ": entity numeric(" + column.precision() + "," + column.scale() + ") vs database "
                                + dbType + "(" + row.get("numeric_precision") + "," + row.get("numeric_scale") + ")");
                    }
                } else if (javaType == LocalDate.class) {
                    expect(problems, where, dbType, "date");
                } else if (javaType == LocalDateTime.class) {
                    expect(problems, where, dbType, "timestamp without time zone");
                } else if (javaType == int.class || javaType == Integer.class) {
                    expect(problems, where, dbType, "integer");
                } else if (javaType == boolean.class) {
                    assertThat(field.getAnnotation(JdbcTypeCode.class)).as(where + " boolean needs an explicit SMALLINT mapping").isNotNull();
                    expect(problems, where, dbType, "smallint");
                } else {
                    problems.add(where + ": unchecked Java type " + javaType);
                }
                boolean entityNullable = field.getAnnotation(Id.class) == null && column.nullable();
                boolean dbNullable = "YES".equals(row.get("is_nullable"));
                if (entityNullable != dbNullable) {
                    problems.add(where + ": entity nullable=" + entityNullable + " vs database " + dbNullable);
                }
            }
            Set<String> unmapped = new HashSet<>(db.keySet());
            unmapped.removeAll(mappedColumns);
            if (!unmapped.isEmpty()) {
                problems.add(table + ": database columns not mapped by the entity: " + unmapped);
            }
        }
        assertThat(problems).as("entity/database mismatches").isEmpty();
        assertThat(mappedTables).as("entities mapped through the position engine").hasSize(14);
        assertThat(checkedColumns).isGreaterThan(35);
    }

    private static void expect(List<String> problems, String where, String actual, String expected) {
        if (!actual.equals(expected)) {
            problems.add(where + ": database type " + actual + ", expected " + expected);
        }
    }

    @Test
    void theSchemaHasTheTwentyTablesAndEveryForeignKeyColumnMatchesItsReferencedColumn() {
        assertThat(jdbc.queryForObject("select count(*) from information_schema.tables where table_schema = 'public' and table_type = 'BASE TABLE'",
                Integer.class)).isEqualTo(20);

        List<Map<String, Object>> foreignKeys = jdbc.queryForList(
                "select c.conrelid::regclass::text as child_table, a.attname as child_column, format_type(a.atttypid, a.atttypmod) as child_type, "
                        + "c.confrelid::regclass::text as parent_table, pa.attname as parent_column, format_type(pa.atttypid, pa.atttypmod) as parent_type "
                        + "from pg_constraint c cross join lateral unnest(c.conkey, c.confkey) as k(ck, pk) "
                        + "join pg_attribute a on a.attrelid = c.conrelid and a.attnum = k.ck "
                        + "join pg_attribute pa on pa.attrelid = c.confrelid and pa.attnum = k.pk "
                        + "where c.contype = 'f' and c.connamespace = 'public'::regnamespace");
        assertThat(foreignKeys).as("foreign key column pairs").hasSize(23);
        for (Map<String, Object> fk : foreignKeys) {
            assertThat(fk.get("child_type")).as(fk.get("child_table") + "." + fk.get("child_column") + " -> "
                    + fk.get("parent_table") + "." + fk.get("parent_column")).isEqualTo(fk.get("parent_type"));
        }
    }

    @Test
    void keysUniquesLengthsAndActiveFlagsMatchTheFinalOfficeSchema() {
        // message_id is VARCHAR(60) in exactly the three agreed tables; reference_id / outbox_id stay VARCHAR(30).
        assertThat(jdbc.queryForList("select table_name from information_schema.columns where table_schema = 'public' and column_name = 'message_id' "
                + "and character_maximum_length = 60 order by table_name", String.class))
                .containsExactly("fc_inbound_fundlink_position_tbl", "fc_inbound_orders_master_tbl", "fc_message_inbox_tbl");
        assertThat(jdbc.queryForList("select distinct character_maximum_length from information_schema.columns where table_schema = 'public' "
                + "and column_name in ('reference_id', 'outbox_id')", Integer.class)).containsExactly(30);

        // Primary keys (composite ones included), in column order.
        Map<String, String> primaryKeys = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList("select c.conrelid::regclass::text as t, string_agg(a.attname, ',' order by k.ord) as cols "
                + "from pg_constraint c cross join lateral unnest(c.conkey) with ordinality as k(attnum, ord) "
                + "join pg_attribute a on a.attrelid = c.conrelid and a.attnum = k.attnum "
                + "where c.contype = 'p' and c.connamespace = 'public'::regnamespace group by c.conrelid")) {
            primaryKeys.put((String) row.get("t"), (String) row.get("cols"));
        }
        assertThat(primaryKeys).hasSize(20)
                .containsEntry("fc_nav_tbl", "security_id,nav_date")
                .containsEntry("fc_position_daily_position_tbl", "security_id,business_date")
                .containsEntry("fc_inbound_fundlink_position_tbl", "message_id,dist_acc_id,security_id,business_date")
                .containsEntry("fc_inbound_orders_master_tbl", "reference_id")
                .containsEntry("fc_message_inbox_tbl", "message_id");

        // Unique constraints: dist_acc_no, order_type_name, (dist_acc_id, security_id).
        assertThat(jdbc.queryForList("select c.conrelid::regclass::text || ':' || string_agg(a.attname, ',' order by a.attname) from pg_constraint c "
                + "join pg_attribute a on a.attrelid = c.conrelid and a.attnum = any (c.conkey) "
                + "where c.contype = 'u' and c.connamespace = 'public'::regnamespace group by c.oid, c.conrelid order by 1", String.class))
                .containsExactly("fc_distributor_account_tbl:dist_acc_no", "fc_order_typ_tbl:order_type_name",
                        "fc_position_master_tbl:dist_acc_id,security_id");

        // SMALLINT active flags, with no 0/1 CHECK constraint in the office schema.
        assertThat(jdbc.queryForList("select table_name from information_schema.columns where table_schema = 'public' and column_name = 'is_active' "
                + "and data_type = 'smallint' order by table_name", String.class))
                .containsExactly("fc_distributor_account_tbl", "fc_fund_family_tbl", "fc_security_tbl", "fc_webhook_config_tbl");
        assertThat(jdbc.queryForList("select pg_get_constraintdef(oid) from pg_constraint where contype = 'c' and connamespace = 'public'::regnamespace "
                + "and pg_get_constraintdef(oid) ilike '%is_active%'", String.class)).isEmpty();
    }
}
