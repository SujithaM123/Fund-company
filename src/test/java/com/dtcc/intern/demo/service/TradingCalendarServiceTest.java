package com.dtcc.intern.demo.service;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TradingCalendarServiceTest {

    // 2027: Monday 25 January is a holiday (so Friday 22 January after 4 PM must roll past the long weekend), Tuesday 26 too.
    private static final Set<LocalDate> HOLIDAYS = Set.of(LocalDate.of(2027, 1, 25), LocalDate.of(2027, 1, 26), LocalDate.of(2026, 12, 25));
    private static final TradingCalendarService IN = TradingCalendarService.of("IN", HOLIDAYS, ZoneId.of("Asia/Kolkata"), LocalTime.of(16, 0));

    private static LocalDateTime at(String s) {
        return LocalDateTime.parse(s);
    }

    @Test
    void weekdaysAreTradingDays_weekendsAndHolidaysAreNot() {
        assertThat(IN.isTradingDay(LocalDate.of(2026, 12, 17))).isTrue();          // Thursday
        assertThat(IN.isTradingDay(LocalDate.of(2026, 12, 19))).isFalse();         // Saturday
        assertThat(IN.isTradingDay(LocalDate.of(2026, 12, 20))).isFalse();         // Sunday
        assertThat(IN.isTradingDay(LocalDate.of(2026, 12, 25))).isFalse();         // holiday on a Friday: not every weekday trades
        assertThat(IN.isTradingDay(LocalDate.of(2026, 12, 24))).as("day before the holiday").isTrue();
    }

    @Test
    void tradeDateBeforeAndAfterTheFourPmIstCutoff() {
        assertThat(IN.assignTradeDate(at("2026-12-17T09:00:00"), LocalDate.of(2026, 12, 17))).isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(IN.assignTradeDate(at("2026-12-17T15:59:59"), LocalDate.of(2026, 12, 17))).isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(IN.assignTradeDate(at("2026-12-17T16:00:00"), LocalDate.of(2026, 12, 17))).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(IN.assignTradeDate(at("2026-12-17T22:00:00"), LocalDate.of(2026, 12, 17))).isEqualTo(LocalDate.of(2026, 12, 18));
    }

    @Test
    void weekendAndHolidayOrdersGoToTheNextValidTradingDate() {
        assertThat(IN.assignTradeDate(at("2026-12-19T11:00:00"), LocalDate.of(2026, 12, 19))).isEqualTo(LocalDate.of(2026, 12, 21));   // Saturday
        assertThat(IN.assignTradeDate(at("2026-12-20T11:00:00"), LocalDate.of(2026, 12, 20))).isEqualTo(LocalDate.of(2026, 12, 21));   // Sunday
        assertThat(IN.assignTradeDate(at("2026-12-25T11:00:00"), LocalDate.of(2026, 12, 25))).isEqualTo(LocalDate.of(2026, 12, 28));   // holiday + weekend
        assertThat(IN.assignTradeDate(at("2026-12-24T17:00:00"), LocalDate.of(2026, 12, 24))).isEqualTo(LocalDate.of(2026, 12, 28));   // after 4 PM, next day is a holiday
    }

    @Test
    void fridayAfterFourPm_whenMondayIsAHoliday_rollsToTheNextValidDateAfterMonday() {
        // Monday 25 and Tuesday 26 January 2027 are holidays: the next valid trading date is Wednesday the 27th
        assertThat(IN.assignTradeDate(at("2027-01-22T17:00:00"), LocalDate.of(2027, 1, 22))).isEqualTo(LocalDate.of(2027, 1, 27));
        assertThat(IN.assignTradeDate(at("2027-01-22T10:00:00"), LocalDate.of(2027, 1, 22))).isEqualTo(LocalDate.of(2027, 1, 22));
        assertThat(IN.nextTradingDay(LocalDate.of(2027, 1, 22))).isEqualTo(LocalDate.of(2027, 1, 27));
    }

    @Test
    void aRequestedLaterValidDateIsKept_andAnEarlierOneIsMovedForward_neverBackwards() {
        assertThat(IN.assignTradeDate(at("2026-12-17T10:00:00"), LocalDate.of(2026, 12, 22))).isEqualTo(LocalDate.of(2026, 12, 22));
        assertThat(IN.assignTradeDate(at("2026-12-17T10:00:00"), LocalDate.of(2026, 12, 15))).isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(IN.assignTradeDate(at("2026-12-17T10:00:00"), LocalDate.of(2026, 12, 26))).as("requested Saturday").isEqualTo(LocalDate.of(2026, 12, 28));
    }

    @Test
    void previousTradingDaySkipsWeekendsAndHolidays() {
        assertThat(IN.previousTradingDay(LocalDate.of(2026, 12, 21))).isEqualTo(LocalDate.of(2026, 12, 18));      // Monday -> Friday
        assertThat(IN.previousTradingDay(LocalDate.of(2026, 12, 28))).isEqualTo(LocalDate.of(2026, 12, 24));      // over the 25th holiday and the weekend
        assertThat(IN.previousTradingDay(LocalDate.of(2027, 1, 27))).isEqualTo(LocalDate.of(2027, 1, 22));
    }

    @Test
    void cutoffAndLatestClosedTradingDay_useTheCalendarZone() {
        LocalDate day = LocalDate.of(2026, 12, 17);
        assertThat(IN.cutoffPassed(day, Instant.parse("2026-12-17T10:29:59Z"))).isFalse();      // 15:59:59 IST
        assertThat(IN.cutoffPassed(day, Instant.parse("2026-12-17T10:30:00Z"))).isTrue();       // 16:00 IST
        assertThat(IN.latestClosedTradingDay(Instant.parse("2026-12-17T10:29:00Z"))).isEqualTo(LocalDate.of(2026, 12, 16));
        assertThat(IN.latestClosedTradingDay(Instant.parse("2026-12-17T10:30:00Z"))).isEqualTo(day);
        assertThat(IN.latestClosedTradingDay(Instant.parse("2026-12-19T12:00:00Z"))).as("Saturday").isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(IN.latestClosedTradingDay(Instant.parse("2026-12-25T12:00:00Z"))).as("holiday").isEqualTo(LocalDate.of(2026, 12, 24));
        assertThat(IN.latestClosedTradingDay(Instant.parse("2026-12-17T20:00:00Z"))).as("01:30 IST next day").isEqualTo(day);
    }

    @Test
    void holidaysAreDataAndMarketsAreIndependent() {
        String csv = "# comment\nIN,2027-03-05,Holi\nUS,2027-01-18,MLK Day\n\nIN,2027-03-06\n";
        Map<String, Set<LocalDate>> loaded = TradingCalendarService.load(new ByteArrayResource(csv.getBytes()));
        TradingCalendarService service = new TradingCalendarService(loaded, "IN", ZoneId.of("Asia/Kolkata"), LocalTime.of(16, 0));
        assertThat(service.isTradingDay("IN", LocalDate.of(2027, 3, 5))).isFalse();
        assertThat(service.isTradingDay("US", LocalDate.of(2027, 3, 5))).as("another market does not share the list").isTrue();
        assertThat(service.isTradingDay("US", LocalDate.of(2027, 1, 18))).isFalse();
        assertThat(service.isTradingDay("IN", LocalDate.of(2027, 1, 18))).isTrue();
        assertThat(service.isTradingDay(LocalDate.of(2027, 3, 5))).as("default market").isFalse();
    }

    @Test
    void aMalformedHolidayFileFailsFast() {
        assertThatThrownBy(() -> TradingCalendarService.load(new ByteArrayResource("IN,not-a-date,x\n".getBytes()))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> TradingCalendarService.load(new ByteArrayResource("garbage\n".getBytes()))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shippedHolidayFileLoadsAndContainsChristmasAsAHoliday() {
        Map<String, Set<LocalDate>> loaded = TradingCalendarService.load(new org.springframework.core.io.ClassPathResource("calendar/holidays.csv"));
        assertThat(loaded.get("IN")).contains(LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 26));
    }
}
