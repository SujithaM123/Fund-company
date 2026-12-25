package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.dto.InboundOrderView;
import com.dtcc.intern.demo.dto.OrderResponse;
import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.entity.InboundOrderAmountChild;
import com.dtcc.intern.demo.entity.InboundOrderExchangeChild;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.entity.InboundOrderSharesChild;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface InboundOrderRepository extends JpaRepository<InboundOrderMaster, String> {

    default Optional<InboundOrderMaster> findMaster(String referenceId) {
        return findById(referenceId);
    }

    /**
     * Claims the order row for the current transaction (SELECT ... FOR UPDATE). A concurrent
     * runner blocks here until the first transaction commits, then sees the new status and skips.
     * Must be called inside a transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from InboundOrderMaster m where m.referenceId = :referenceId")
    Optional<InboundOrderMaster> lockMaster(@Param("referenceId") String referenceId);

    /** Orders of a trade date and status in processing order: received_at, then reference_id. */
    @Query("select m from InboundOrderMaster m where m.tradeDate = :tradeDate and m.status = :status "
            + "order by m.receivedAt, m.referenceId")
    List<InboundOrderMaster> findByTradeDateAndStatus(@Param("tradeDate") LocalDate tradeDate, @Param("status") String status);

    /** Orders of a trade date not yet CONFIRMED or REJECTED. */
    @Query("select count(m) from InboundOrderMaster m where m.tradeDate = :tradeDate and m.status not in ('CONFIRMED', 'REJECTED')")
    int countNonTerminalForDate(@Param("tradeDate") LocalDate tradeDate);

    /** Non-terminal orders on trade dates strictly before the given date. */
    @Query("select count(m) from InboundOrderMaster m where m.tradeDate < :tradeDate and m.status not in ('CONFIRMED', 'REJECTED')")
    int countUnresolvedBefore(@Param("tradeDate") LocalDate tradeDate);

    @Query("select count(m) from InboundOrderMaster m where m.messageId = :messageId and m.status = :status")
    int countByMessageAndStatus(@Param("messageId") String messageId, @Param("status") String status);

    @Query("select a from InboundOrderAmountChild a where a.referenceId = :referenceId")
    Optional<InboundOrderAmountChild> findAmountChild(@Param("referenceId") String referenceId);

    @Query("select s from InboundOrderSharesChild s where s.referenceId = :referenceId")
    Optional<InboundOrderSharesChild> findSharesChild(@Param("referenceId") String referenceId);

    @Query("select e from InboundOrderExchangeChild e where e.referenceId = :referenceId")
    Optional<InboundOrderExchangeChild> findExchangeChild(@Param("referenceId") String referenceId);

    default InboundOrderView toView(InboundOrderMaster master) {
        String ref = master.referenceId();
        return new InboundOrderView(master, findAmountChild(ref).orElse(null), findSharesChild(ref).orElse(null),
                findExchangeChild(ref).orElse(null));
    }

    /** Statement-style update (flush first, clear after) so no stale managed copy of the order survives in the transaction. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update InboundOrderMaster m set m.status = :status where m.referenceId = :referenceId")
    void updateStatus(@Param("referenceId") String referenceId, @Param("status") String status);

    @Query(value = "select new com.dtcc.intern.demo.dto.OrderResponse(m.referenceId, m.messageId, m.batchId, m.orderTypeCode, "
            + "m.distAccId, m.securityId, m.tradeDate, m.receivedAt, m.status, a.amount, a.currencyCode, "
            + "coalesce(s.shares, e.shares), e.destinationSecurityId) "
            + "from InboundOrderMaster m "
            + "left join InboundOrderAmountChild a on a.referenceId = m.referenceId "
            + "left join InboundOrderSharesChild s on s.referenceId = m.referenceId "
            + "left join InboundOrderExchangeChild e on e.referenceId = m.referenceId "
            + "where (cast(:tradeDate as LocalDate) is null or m.tradeDate = :tradeDate) and (:status is null or m.status = :status) "
            + "and (:orderType is null or m.orderTypeCode = :orderType) and (:distAccId is null or m.distAccId = :distAccId) "
            + "and (:securityId is null or m.securityId = :securityId) and (:messageId is null or m.messageId = :messageId) "
            + "order by m.tradeDate, m.receivedAt, m.referenceId",
            countQuery = "select count(m) from InboundOrderMaster m "
                    + "where (cast(:tradeDate as LocalDate) is null or m.tradeDate = :tradeDate) and (:status is null or m.status = :status) "
                    + "and (:orderType is null or m.orderTypeCode = :orderType) and (:distAccId is null or m.distAccId = :distAccId) "
                    + "and (:securityId is null or m.securityId = :securityId) and (:messageId is null or m.messageId = :messageId)")
    Page<OrderResponse> searchOrders(@Param("tradeDate") LocalDate tradeDate, @Param("status") String status,
                                     @Param("orderType") String orderType, @Param("distAccId") String distAccId,
                                     @Param("securityId") String securityId, @Param("messageId") String messageId,
                                     Pageable pageable);

    default PageResponse<OrderResponse> findPage(LocalDate tradeDate, String status, String orderType, String distAccId,
                                                 String securityId, String messageId, int page, int size) {
        return Paging.toResponse(searchOrders(tradeDate, Paging.blankToNull(status), Paging.blankToNull(orderType),
                Paging.blankToNull(distAccId), Paging.blankToNull(securityId), Paging.blankToNull(messageId),
                Paging.of(page, size)), page, size);
    }
}
