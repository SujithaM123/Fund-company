package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.entity.DailyPosition;
import com.dtcc.intern.demo.entity.PositionMaster;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Position master (current holdings); daily positions arrive in a later milestone. Native SQL is used only for the
 * single-statement credit-or-create upsert (INSERT ... ON CONFLICT), which JPQL cannot express and which is the
 * PostgreSQL-safe way to handle concurrent first inserts: a failed INSERT would abort the whole
 * PostgreSQL transaction, unlike the Oracle behaviour the earlier code relied on.
 */
public interface PositionRepository extends JpaRepository<PositionMaster, String> {

    /** Locks the position row, if any, until the current transaction ends. Callers lock rows in (account, security) order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PositionMaster p where p.distAccId = :distAccId and p.securityId = :securityId")
    Optional<PositionMaster> findPositionForUpdate(@Param("distAccId") String distAccId, @Param("securityId") String securityId);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PositionMaster p set p.currentUnits = p.currentUnits + :delta, p.updatedAt = :now "
            + "where p.distAccId = :distAccId and p.securityId = :securityId")
    int addUnits(@Param("distAccId") String distAccId, @Param("securityId") String securityId,
                 @Param("delta") BigDecimal delta, @Param("now") LocalDateTime now);

    /** Atomic credit-or-create: a concurrent first insert for the same account/security adds to the winner's row. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO fc_position_master_tbl (position_id, dist_acc_id, security_id, current_units, updated_at) "
            + "VALUES (:positionId, :distAccId, :securityId, :delta, :now) "
            + "ON CONFLICT (dist_acc_id, security_id) DO UPDATE SET "
            + "current_units = fc_position_master_tbl.current_units + EXCLUDED.current_units, updated_at = EXCLUDED.updated_at",
            nativeQuery = true)
    int creditOrCreate(@Param("positionId") String positionId, @Param("distAccId") String distAccId,
                       @Param("securityId") String securityId, @Param("delta") BigDecimal delta,
                       @Param("now") LocalDateTime now);

    /**
     * Adds a signed delta to a holding. Debits always target a row the caller already locked and
     * fail if it is missing. A credit creates the position if needed; the unique constraint plus
     * ON CONFLICT make that safe when two transactions create it at the same time.
     */
    default void applyDelta(String distAccId, String securityId, BigDecimal delta) {
        LocalDateTime now = LocalDateTime.now();
        if (delta.signum() < 0) {
            if (addUnits(distAccId, securityId, delta, now) == 0) {
                throw new IllegalStateException("Cannot debit missing position " + distAccId + "/" + securityId);
            }
            return;
        }
        creditOrCreate(Ids.newId("POS"), distAccId, securityId, delta, now);
    }

    @Query(value = "select p from PositionMaster p where (:distAccId is null or p.distAccId = :distAccId) "
            + "and (:securityId is null or p.securityId = :securityId) order by p.distAccId, p.securityId",
            countQuery = "select count(p) from PositionMaster p where (:distAccId is null or p.distAccId = :distAccId) "
                    + "and (:securityId is null or p.securityId = :securityId)")
    Page<PositionMaster> search(@Param("distAccId") String distAccId, @Param("securityId") String securityId, Pageable pageable);

    default PageResponse<PositionMaster> findPage(String distAccId, String securityId, int page, int size) {
        return Paging.toResponse(search(Paging.blankToNull(distAccId), Paging.blankToNull(securityId), Paging.of(page, size)), page, size);
    }

    @Query("select sum(p.currentUnits) from PositionMaster p where p.securityId = :securityId")
    BigDecimal sumUnits(@Param("securityId") String securityId);

    default BigDecimal sumCurrentUnitsBySecurity(String securityId) {
        return Paging.orZero(sumUnits(securityId));
    }

    @Query("select d from DailyPosition d where d.securityId = :securityId and d.businessDate = :businessDate")
    Optional<DailyPosition> findDailyPosition(@Param("securityId") String securityId, @Param("businessDate") LocalDate businessDate);

    @Query(value = "select d from DailyPosition d where (cast(:businessDate as LocalDate) is null or d.businessDate = :businessDate) "
            + "and (:securityId is null or d.securityId = :securityId) order by d.businessDate desc, d.securityId",
            countQuery = "select count(d) from DailyPosition d where (cast(:businessDate as LocalDate) is null or d.businessDate = :businessDate) "
                    + "and (:securityId is null or d.securityId = :securityId)")
    Page<DailyPosition> searchDaily(@Param("businessDate") LocalDate businessDate, @Param("securityId") String securityId, Pageable pageable);

    default PageResponse<DailyPosition> findDailyPage(LocalDate businessDate, String securityId, int page, int size) {
        return Paging.toResponse(searchDaily(businessDate, Paging.blankToNull(securityId), Paging.of(page, size)), page, size);
    }

    /** Idempotent by (security_id, business_date): a repeat run replaces the existing row instead of duplicating it. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO fc_position_daily_position_tbl (security_id, business_date, opening_units, buy_units, sell_units, "
            + "closing_units, generated_at) VALUES (:securityId, :businessDate, :opening, :buy, :sell, :closing, :now) "
            + "ON CONFLICT (security_id, business_date) DO UPDATE SET opening_units = EXCLUDED.opening_units, "
            + "buy_units = EXCLUDED.buy_units, sell_units = EXCLUDED.sell_units, closing_units = EXCLUDED.closing_units, "
            + "generated_at = EXCLUDED.generated_at",
            nativeQuery = true)
    int upsertDaily(@Param("securityId") String securityId, @Param("businessDate") LocalDate businessDate,
                    @Param("opening") BigDecimal opening, @Param("buy") BigDecimal buy, @Param("sell") BigDecimal sell,
                    @Param("closing") BigDecimal closing, @Param("now") LocalDateTime now);

    default void upsertDailyPosition(String securityId, LocalDate businessDate, BigDecimal opening, BigDecimal buy,
                                     BigDecimal sell, BigDecimal closing) {
        upsertDaily(securityId, businessDate, opening, buy, sell, closing, LocalDateTime.now());
    }

    /** The most recent business date that has daily positions, or null when none exist. */
    @Query("select max(d.businessDate) from DailyPosition d")
    LocalDate findLatestDailyDate();

    @Query("select count(d) from DailyPosition d where d.businessDate = :businessDate")
    long countDailyPositions(@Param("businessDate") LocalDate businessDate);

    default boolean dailyPositionExists(LocalDate businessDate) {
        return countDailyPositions(businessDate) > 0;
    }
}
