package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.entity.DistributorAccount;
import com.dtcc.intern.demo.entity.Security;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** Read-only lookups of security and distributor account master data. This application never writes these tables. */
public interface MasterDataRepository extends Repository<Security, String> {

    @Query("select s from Security s where s.securityId = :securityId")
    Optional<Security> findSecurity(@Param("securityId") String securityId);

    @Query("select s from Security s order by s.securityId")
    List<Security> findAllSecurities();

    /** The flag is bound as a parameter (not the JPQL literal true) so Hibernate applies the SMALLINT 0/1 mapping. */
    @Query("select s from Security s where s.active = :active order by s.securityId")
    List<Security> findAllByActive(@Param("active") boolean active);

    default List<Security> findAllActiveSecurities() {
        return findAllByActive(true);
    }

    @Query("select a from DistributorAccount a where a.distAccId = :distAccId")
    Optional<DistributorAccount> findDistributorAccount(@Param("distAccId") String distAccId);
}
