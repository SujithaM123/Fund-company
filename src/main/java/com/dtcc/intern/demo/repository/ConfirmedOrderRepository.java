package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.dto.ConfirmationResponse;
import com.dtcc.intern.demo.entity.ConfirmedOrderMaster;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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

    /** Confirmation joined with the exchange child (and the destination security from the inbound exchange child). */
    @Query("select new com.dtcc.intern.demo.dto.ConfirmationResponse(c.referenceId, c.orderTypeCode, c.nav, c.units, c.amount, "
            + "c.confirmedAt, ic.destinationSecurityId, x.destinationNav, x.destinationUnits) "
            + "from ConfirmedOrderMaster c "
            + "left join ConfirmedOrderExchangeChild x on x.referenceId = c.referenceId "
            + "left join InboundOrderExchangeChild ic on ic.referenceId = c.referenceId "
            + "where c.referenceId = :referenceId")
    Optional<ConfirmationResponse> findConfirmation(@Param("referenceId") String referenceId);
}
