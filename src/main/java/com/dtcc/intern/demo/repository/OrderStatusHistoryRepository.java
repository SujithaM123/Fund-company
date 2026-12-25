package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.entity.OrderStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

public interface OrderStatusHistoryRepository extends JpaRepository<OrderStatusHistory, String> {

    @Transactional
    @Modifying(flushAutomatically = true)
    @Query("insert into OrderStatusHistory (historyId, referenceId, status, statusAt, remarks) "
            + "values (:historyId, :referenceId, :status, :statusAt, :remarks)")
    int insertHistory(@Param("historyId") String historyId, @Param("referenceId") String referenceId,
                      @Param("status") String status, @Param("statusAt") LocalDateTime statusAt, @Param("remarks") String remarks);

    /** Appends one history row; the current master status and the history must always agree. */
    default void append(String referenceId, String status, String remarks) {
        String trimmed = remarks != null && remarks.length() > 500 ? remarks.substring(0, 500) : remarks;
        insertHistory(Ids.newId("HIS"), referenceId, status, LocalDateTime.now(), trimmed);
    }

    /** Ordered by time, then by lifecycle step so rows written in the same instant still read in order. */
    @Query("select h from OrderStatusHistory h where h.referenceId = :referenceId order by h.statusAt, "
            + "case h.status when 'RECEIVED' then 1 when 'VALIDATED' then 2 when 'WAITING_FOR_NAV' then 3 when 'PRICED' then 4 else 5 end, "
            + "h.historyId")
    List<OrderStatusHistory> findByReferenceId(@Param("referenceId") String referenceId);
}
