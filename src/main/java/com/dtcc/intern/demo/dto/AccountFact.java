package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.entity.DistributorAccount;

/** Drools fact: distributor account lookup result. */
public record AccountFact(String distAccId, boolean exists, boolean active) {

    public static AccountFact from(String distAccId, DistributorAccount account) {
        return new AccountFact(distAccId, account != null, account != null && account.active());
    }
}
