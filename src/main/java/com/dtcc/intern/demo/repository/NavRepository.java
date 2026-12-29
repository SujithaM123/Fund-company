package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.entity.Nav;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

public interface NavRepository extends JpaRepository<Nav, Nav.Key> {

    default Optional<Nav> findNav(String securityId, LocalDate navDate) {
        return findById(new Nav.Key(securityId, navDate));
    }

    /** INSERT ... ON CONFLICT DO NOTHING (native): never overwrites a posted NAV and never aborts the transaction on a duplicate. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "INSERT INTO fc_nav_tbl (security_id, nav_date, nav_value) VALUES (:securityId, :navDate, :navValue) "
            + "ON CONFLICT (security_id, nav_date) DO NOTHING", nativeQuery = true)
    int insertNav(@Param("securityId") String securityId, @Param("navDate") LocalDate navDate, @Param("navValue") BigDecimal navValue);

    /**
     * Inserts one NAV. Returns false, leaving the stored value untouched, when a NAV already
     * exists for the security/date - a posted NAV is never overwritten, and two concurrent
     * generators cannot both publish one.
     */
    default boolean insertIfAbsent(String securityId, LocalDate navDate, BigDecimal navValue) {
        return insertNav(securityId, navDate, navValue) > 0;
    }

    @Query(value = "select n from Nav n where (cast(:navDate as LocalDate) is null or n.navDate = :navDate) "
            + "and (:securityId is null or n.securityId = :securityId) order by n.navDate desc, n.securityId",
            countQuery = "select count(n) from Nav n where (cast(:navDate as LocalDate) is null or n.navDate = :navDate) "
                    + "and (:securityId is null or n.securityId = :securityId)")
    Page<Nav> search(@Param("navDate") LocalDate navDate, @Param("securityId") String securityId, Pageable pageable);

    default PageResponse<Nav> findPage(LocalDate navDate, String securityId, int page, int size) {
        return Paging.toResponse(search(navDate, Paging.blankToNull(securityId), Paging.of(page, size)), page, size);
    }
}
