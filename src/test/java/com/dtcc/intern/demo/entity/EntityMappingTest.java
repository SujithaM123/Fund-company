package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Table;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Database-free guard of the final office schema: the entity column lengths that were widened or must stay fixed.
 * (The full catalog comparison is SchemaMetadataTest, which needs a PostgreSQL database.)
 */
class EntityMappingTest {

    private static int length(Class<?> entity, String column) {
        for (Field field : entity.getDeclaredFields()) {
            Column annotation = field.getAnnotation(Column.class);
            if (annotation != null && annotation.name().equals(column)) {
                return annotation.length();
            }
        }
        throw new AssertionError(entity.getSimpleName() + " has no column " + column);
    }

    @Test
    void messageIdIsSixtyCharactersInTheThreeFinalTables() {
        assertThat(length(MessageInbox.class, "message_id")).isEqualTo(60);
        assertThat(length(InboundOrderMaster.class, "message_id")).isEqualTo(60);
        // FundlinkPosition (third message_id table) arrives with the reconciliation milestone
    }

    @Test
    void referenceAndOutboxIdsStayThirtyCharacters() {
        assertThat(length(InboundOrderMaster.class, "reference_id")).isEqualTo(30);
        assertThat(length(ConfirmedOrderMaster.class, "reference_id")).isEqualTo(30);
        assertThat(length(OrderStatusHistory.class, "reference_id")).isEqualTo(30);
        assertThat(length(MessageOutbox.class, "outbox_id")).isEqualTo(30);
    }

    @Test
    void noOtherMessageIdColumnIsStillThirty() {
        List<String> stale = new ArrayList<>();
        for (Class<?> type : List.of(MessageInbox.class, InboundOrderMaster.class, MessageOutbox.class)) {
            for (Field field : type.getDeclaredFields()) {
                Column annotation = field.getAnnotation(Column.class);
                if (annotation != null && annotation.name().equals("message_id") && annotation.length() != 60) {
                    stale.add(type.getAnnotation(Table.class).name());
                }
            }
        }
        assertThat(stale).isEmpty();
    }
}
