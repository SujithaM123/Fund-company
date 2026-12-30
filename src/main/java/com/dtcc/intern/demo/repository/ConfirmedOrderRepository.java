package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.dto.ConfirmationResponse;
import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.entity.ConfirmedOrderMaster;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

public interface ConfirmedOrderRepository extends JpaRepository<ConfirmedOrderMaster, String> {

    /** Plain INSERT (never a merge): a duplicate confirmation fails loudly and rolls the transaction back. */
    @Transactional
    @Modifying(flushAutomatically = true)
    @Query("insert into ConfirmedOrderMaster (referenceId, orderTypeCode, nav, units, amount, confirmedAt) "
            + "values (:referenceId, :orderTypeCode, :nav, :units, :amount, :confirmedAt)")
    int insertMaster(@Param("referenceId") String referenceId, @Param("orderTypeCode") String orderTypeCode,
                     @Param("nav") BigDecimal nav, @Param("units") BigDecimal units, @Param("amount") BigDecimal amount,
                     @Param("confirmedAt") LocalDateTime confirmedAt);

    default void insertConfirmedMaster(String referenceId, String orderTypeCode, BigDecimal nav, BigDecimal units, BigDecimal amount) {
        insertMaster(referenceId, orderTypeCode, nav, units, amount, LocalDateTime.now());
    }

    @Transactional
    @Modifying(flushAutomatically = true)
    @Query("insert into ConfirmedOrderExchangeChild (referenceId, destinationNav, destinationUnits) "
            + "values (:referenceId, :destinationNav, :destinationUnits)")
    int insertConfirmedExchangeChild(@Param("referenceId") String referenceId, @Param("destinationNav") BigDecimal destinationNav,
                                     @Param("destinationUnits") BigDecimal destinationUnits);

    default boolean exists(String referenceId) {
        return existsById(referenceId);
    }

    default Optional<ConfirmedOrderMaster> findConfirmedMaster(String referenceId) {
        return findById(referenceId);
    }

    /**
     * Confirmed orders joined with the inbound order (trade date, account, security) and, for exchanges, both
     * exchange children (destination security from the inbound leg, destination NAV and units from the confirmed leg).
     * Both filters are optional; newest trade date first, then reference id.
     */
    @Query(value = "select new com.dtcc.intern.demo.dto.ConfirmationResponse(c.referenceId, c.orderTypeCode, m.tradeDate, m.distAccId, "
            + "m.securityId, c.nav, c.units, c.amount, c.confirmedAt, ic.destinationSecurityId, x.destinationNav, x.destinationUnits) "
            + "from ConfirmedOrderMaster c "
            + "join InboundOrderMaster m on m.referenceId = c.referenceId "
            + "left join ConfirmedOrderExchangeChild x on x.referenceId = c.referenceId "
            + "left join InboundOrderExchangeChild ic on ic.referenceId = c.referenceId "
            + "where (cast(:tradeDate as LocalDate) is null or m.tradeDate = :tradeDate) "
            + "and (:referenceId is null or c.referenceId = :referenceId) "
            + "order by m.tradeDate desc, c.referenceId",
            countQuery = "select count(c) from ConfirmedOrderMaster c join InboundOrderMaster m on m.referenceId = c.referenceId "
                    + "where (cast(:tradeDate as LocalDate) is null or m.tradeDate = :tradeDate) "
                    + "and (:referenceId is null or c.referenceId = :referenceId)")
    Page<ConfirmationResponse> searchConfirmations(@Param("tradeDate") LocalDate tradeDate, @Param("referenceId") String referenceId,
                                                   Pageable pageable);

    default PageResponse<ConfirmationResponse> findConfirmationPage(LocalDate tradeDate, String referenceId, int page, int size) {
        return Paging.toResponse(searchConfirmations(tradeDate, Paging.blankToNull(referenceId), Paging.of(page, size)), page, size);
    }
}
