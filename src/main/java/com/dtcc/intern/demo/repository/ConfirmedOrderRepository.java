package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.entity.ConfirmedOrderMaster;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Milestone 1: read-only duplicate check used by receipt validation ("order is not a duplicate"). Nothing confirms an order
 * yet, so the table stays empty. Confirmation inserts and the unit queries arrive with the execution milestone.
 */
public interface ConfirmedOrderRepository extends JpaRepository<ConfirmedOrderMaster, String> {

    default boolean exists(String referenceId) {
        return existsById(referenceId);
    }
}
