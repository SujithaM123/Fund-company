package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.dto.InboxResponse;
import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.entity.MessageInbox;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** findById(messageId) comes from JpaRepository. */
public interface MessageInboxRepository extends JpaRepository<MessageInbox, String> {

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update MessageInbox m set m.processingStatus = :status where m.messageId = :messageId")
    void updateStatus(@Param("messageId") String messageId, @Param("status") String status);

    @Query(value = "select m from MessageInbox m where (:messageType is null or m.messageType = :messageType) "
            + "and (:status is null or m.processingStatus = :status) "
            + "order by m.receivedAt desc, m.messageId",
            countQuery = "select count(m) from MessageInbox m where (:messageType is null or m.messageType = :messageType) "
                    + "and (:status is null or m.processingStatus = :status)")
    Page<MessageInbox> search(@Param("messageType") String messageType, @Param("status") String status, Pageable pageable);

    /** Order counts per status for the given messages: rows of (message_id, status, count). */
    @Query("select o.messageId, o.status, count(o) from InboundOrderMaster o where o.messageId in :messageIds "
            + "group by o.messageId, o.status order by o.messageId, o.status")
    List<Object[]> orderCountsByStatus(@Param("messageIds") Collection<String> messageIds);

    default PageResponse<InboxResponse> findPage(String messageType, String status, int page, int size) {
        Page<MessageInbox> rows = search(Paging.blankToNull(messageType), Paging.blankToNull(status), Paging.of(page, size));
        Map<String, Map<String, Integer>> counts = new HashMap<>();
        if (rows.hasContent()) {
            for (Object[] row : orderCountsByStatus(rows.getContent().stream().map(MessageInbox::messageId).toList())) {
                counts.computeIfAbsent((String) row[0], k -> new LinkedHashMap<>()).put((String) row[1], ((Number) row[2]).intValue());
            }
        }
        List<InboxResponse> items = rows.getContent().stream()
                .map(r -> new InboxResponse(r.messageId(), r.messageType(), r.receivedAt(), r.processingStatus(),
                        counts.getOrDefault(r.messageId(), Map.of())))
                .toList();
        return PageResponse.of(items, page, size, rows.getTotalElements());
    }
}
