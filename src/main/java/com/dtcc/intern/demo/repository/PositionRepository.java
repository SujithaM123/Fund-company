package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.dto.PageResponse;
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
}
