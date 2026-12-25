package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.entity.DeliveryStatus;
import com.dtcc.intern.demo.entity.MessageOutbox;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Persists intended outgoing payloads only. This phase never sends anything: delivery_status
 * stays PENDING and retry_count stays 0 until a real transport exists.
 */
public interface OutboxRepository extends JpaRepository<MessageOutbox, String> {

    /** INSERT ... ON CONFLICT DO NOTHING (native): a duplicate id must not abort the surrounding PostgreSQL transaction. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO fc_message_outbox_tbl (outbox_id, message_type, payload, delivery_status, retry_count, created_at, updated_at) "
            + "VALUES (:outboxId, :messageType, :payload, :status, 0, :now, :now) ON CONFLICT (outbox_id) DO NOTHING",
            nativeQuery = true)
    int insertPending(@Param("outboxId") String outboxId, @Param("messageType") String messageType,
                      @Param("payload") String payload, @Param("status") String status, @Param("now") LocalDateTime now);

    /**
     * Inserts a PENDING event under its stable id. Returns false when that id already exists (the
     * event was already recorded), so a rerun or a redelivered input never creates a duplicate.
     */
    default boolean insertPendingIfAbsent(String outboxId, String messageType, String payloadJson) {
        return insertPending(outboxId, messageType, payloadJson, DeliveryStatus.PENDING.name(), LocalDateTime.now()) > 0;
    }

    default boolean exists(String outboxId) {
        return existsById(outboxId);
    }

    @Query(value = "select o from MessageOutbox o where (:messageType is null or o.messageType = :messageType) "
            + "and (:deliveryStatus is null or o.deliveryStatus = :deliveryStatus) "
            + "and (cast(:from as LocalDateTime) is null or o.createdAt >= :from) and (cast(:to as LocalDateTime) is null or o.createdAt < :to) "
            + "order by o.createdAt desc, o.outboxId",
            countQuery = "select count(o) from MessageOutbox o where (:messageType is null or o.messageType = :messageType) "
                    + "and (:deliveryStatus is null or o.deliveryStatus = :deliveryStatus) "
                    + "and (cast(:from as LocalDateTime) is null or o.createdAt >= :from) and (cast(:to as LocalDateTime) is null or o.createdAt < :to)")
    Page<MessageOutbox> search(@Param("messageType") String messageType, @Param("deliveryStatus") String deliveryStatus,
                               @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, Pageable pageable);

    default PageResponse<MessageOutbox> findPage(String messageType, String deliveryStatus, LocalDate createdFrom, LocalDate createdTo,
                                                 int page, int size) {
        return Paging.toResponse(search(Paging.blankToNull(messageType), Paging.blankToNull(deliveryStatus),
                createdFrom == null ? null : createdFrom.atStartOfDay(),
                createdTo == null ? null : createdTo.plusDays(1).atStartOfDay(), Paging.of(page, size)), page, size);
    }
}
