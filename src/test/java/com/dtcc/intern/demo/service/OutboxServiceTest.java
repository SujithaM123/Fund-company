package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.exception.RuleCode;
import com.dtcc.intern.demo.repository.Ids;
import com.dtcc.intern.demo.repository.OutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 17);

    private OutboxRepository repository;
    private OutboxService service;

    @BeforeEach
    void setUp() {
        repository = mock(OutboxRepository.class);
        service = new OutboxService(repository);
    }

    private static InboundOrderMaster master(String ref) {
        return new InboundOrderMaster(ref, "MSG001", "BATCH001", "E01", "ACC0122", "US0000000010", DATE, LocalDateTime.now(), "WAITING_FOR_NAV");
    }

    @Test
    void stableIds_areDeterministicAndNeverExceedThirtyCharacters() {
        for (String ref : new String[]{"ORD001", "20261221000000001", "X".repeat(30), "Y".repeat(26), "Z".repeat(27)}) {
            for (String prefix : new String[]{"ACK-", "REJ-", "CNF-", "RCO-"}) {
                String id = Ids.stableId(prefix, ref);
                assertThat(id).hasSizeLessThanOrEqualTo(30).startsWith(prefix);
                assertThat(Ids.stableId(prefix, ref)).isEqualTo(id);
            }
        }
        assertThat(Ids.stableId("ACK-", "ORD001")).isEqualTo("ACK-ORD001");     // readable when it fits
    }

    @Test
    void longReferences_getDistinctDigestIdsInsteadOfAmbiguousTruncation() {
        String a = Ids.stableId("CNF-", "A".repeat(29) + "1");
        String b = Ids.stableId("CNF-", "A".repeat(29) + "2");
        assertThat(a).isNotEqualTo(b).hasSize(30);
    }

    @Test
    void newIds_areUniqueAndFitTheColumn() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            String id = Ids.newId("HIS");
            assertThat(id).hasSize(30);
            seen.add(id);
        }
        assertThat(seen).hasSize(10_000);
    }

    @Test
    void ack_isStoredUnderItsStableIdWithMatchingEventIdInPayload() {
        service.recordAck(master("20261221000000001"));

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(repository).insertPendingIfAbsent(eq("ACK-20261221000000001"), eq("ACK"), json.capture());
        assertThat(json.getValue()).contains("\"eventId\":\"ACK-20261221000000001\"").contains("\"referenceId\":\"20261221000000001\"")
                .contains("\"tradeDate\":\"2026-12-17\"").contains("\"status\":\"ACK\"");
    }

    @Test
    void recordingTheSameEventTwice_relyOnThePrimaryKey_soNoSecondRowIsCreated() {
        when(repository.insertPendingIfAbsent(eq("ACK-ORD001"), eq("ACK"), anyString())).thenReturn(true, false);
        service.recordAck(master("ORD001"));
        service.recordAck(master("ORD001"));
        // both calls use the identical id; the repository (primary key) turns the second into a no-op
        verify(repository, org.mockito.Mockito.times(2)).insertPendingIfAbsent(eq("ACK-ORD001"), eq("ACK"), anyString());
    }

    @Test
    void rejection_carriesStageCodeAndReason() {
        service.recordRejection(master("ORD006"), "FINAL", RuleCode.FC_SHARES_ACTUAL, "Requested exchange shares exceed actual holdings");

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(repository).insertPendingIfAbsent(eq("REJ-ORD006"), eq("REJECTION"), json.capture());
        assertThat(json.getValue()).contains("\"stage\":\"FINAL\"").contains("\"errorCode\":\"FC_SHARES_ACTUAL\"")
                .contains("\"reason\":\"Requested exchange shares exceed actual holdings\"");
    }

}
