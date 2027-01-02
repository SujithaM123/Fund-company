package com.dtcc.intern.demo.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The trading calendar: Saturdays, Sundays and the configured market holidays are non-trading days, and the trading day
 * closes at a fixed local cutoff (default 16:00 Asia/Kolkata). Holidays are data, not code: they are read once at startup from
 * a CSV (market,date,description; fc.calendar.holiday-file, classpath or file:) so adding or correcting a holiday needs no code
 * change. The calendar is keyed by market because different fund markets have different holidays; the schema has no market
 * on securities or funds, so every security currently uses the configured default market (fc.calendar.market).
 * <p>
 * Separate from the business validation rules: it only answers "is this a trading day", "which trade date does an order
 * received at this time get" and "has this trade date's cutoff passed".
 */
@Service
public class TradingCalendarService {

    private static final int MAX_SCAN_DAYS = 400;

    private final Map<String, Set<LocalDate>> holidaysByMarket;
    private final String defaultMarket;
    private final ZoneId zone;
    private final LocalTime cutoff;

    @Autowired
    public TradingCalendarService(@Value("${fc.calendar.holiday-file:classpath:calendar/holidays.csv}") Resource holidayFile,
                                  @Value("${fc.calendar.market:IN}") String defaultMarket,
                                  @Value("${fc.calendar.zone:Asia/Kolkata}") String zone,
                                  @Value("${fc.calendar.cutoff:16:00}") String cutoff) {
        this(load(holidayFile), defaultMarket, ZoneId.of(zone), LocalTime.parse(cutoff));
    }

    public TradingCalendarService(Map<String, Set<LocalDate>> holidaysByMarket, String defaultMarket, ZoneId zone, LocalTime cutoff) {
        Map<String, Set<LocalDate>> copy = new HashMap<>();
        holidaysByMarket.forEach((market, dates) -> copy.put(market.toUpperCase(), Set.copyOf(dates)));
        this.holidaysByMarket = Map.copyOf(copy);
        this.defaultMarket = defaultMarket.toUpperCase();
        this.zone = zone;
        this.cutoff = cutoff;
    }

    /** Calendar for tests and tools: one market, given holidays. */
    public static TradingCalendarService of(String market, Set<LocalDate> holidays, ZoneId zone, LocalTime cutoff) {
        return new TradingCalendarService(Map.of(market, holidays), market, zone, cutoff);
    }

    static Map<String, Set<LocalDate>> load(Resource file) {
        Map<String, Set<LocalDate>> result = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            int number = 0;
            while ((line = reader.readLine()) != null) {
                number++;
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                String[] parts = trimmed.split(",", 3);
                if (parts.length < 2) {
                    throw new IllegalStateException("Invalid holiday line " + number + " in " + file + ": '" + line + "'");
                }
                try {
                    result.computeIfAbsent(parts[0].trim().toUpperCase(), k -> new HashSet<>()).add(LocalDate.parse(parts[1].trim()));
                } catch (RuntimeException e) {
                    throw new IllegalStateException("Invalid holiday date on line " + number + " in " + file + ": '" + line + "'", e);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the holiday calendar " + file, e);
        }
        return result;
    }

    public ZoneId zone() {
        return zone;
    }

    public LocalTime cutoff() {
        return cutoff;
    }

    public boolean isTradingDay(LocalDate date) {
        return isTradingDay(defaultMarket, date);
    }

    public boolean isTradingDay(String market, LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
            return false;
        }
        return !holidaysByMarket.getOrDefault(market.toUpperCase(), Set.of()).contains(date);
    }

    /** The date itself when it is a trading day, otherwise the next trading day. */
    public LocalDate onOrNextTradingDay(LocalDate date) {
        LocalDate d = date;
        for (int i = 0; i < MAX_SCAN_DAYS; i++) {
            if (isTradingDay(d)) {
                return d;
            }
            d = d.plusDays(1);
        }
        throw new IllegalStateException("No trading day within " + MAX_SCAN_DAYS + " days after " + date + " - check the holiday calendar");
    }

    /** The first trading day strictly after the date. */
    public LocalDate nextTradingDay(LocalDate date) {
        return onOrNextTradingDay(date.plusDays(1));
    }

    /** The last trading day strictly before the date (skips weekends and holidays). */
    public LocalDate previousTradingDay(LocalDate date) {
        LocalDate d = date.minusDays(1);
        for (int i = 0; i < MAX_SCAN_DAYS; i++) {
            if (isTradingDay(d)) {
                return d;
            }
            d = d.minusDays(1);
        }
        throw new IllegalStateException("No trading day within " + MAX_SCAN_DAYS + " days before " + date + " - check the holiday calendar");
    }

    /**
     * Earliest trade date an order received at this local time can get: the same day when it is a trading day and the time is
     * before the cutoff; otherwise the next trading day (after the cutoff, or on a weekend or holiday).
     */
    public LocalDate earliestTradeDate(LocalDateTime receivedLocal) {
        LocalDate day = receivedLocal.toLocalDate();
        if (isTradingDay(day) && receivedLocal.toLocalTime().isBefore(cutoff)) {
            return day;
        }
        return nextTradingDay(day);
    }

    public LocalDate earliestTradeDate(Instant received) {
        return earliestTradeDate(LocalDateTime.ofInstant(received, zone));
    }

    /** Trade date for an order received at the given time that asks for {@code requested}: never earlier than the earliest, always a trading day. */
    public LocalDate assignTradeDate(LocalDateTime receivedLocal, LocalDate requested) {
        LocalDate earliest = earliestTradeDate(receivedLocal);
        LocalDate wanted = requested == null || requested.isBefore(earliest) ? earliest : requested;
        return onOrNextTradingDay(wanted);
    }

    /** Whether the trading day's cutoff has passed at the given instant. */
    public boolean cutoffPassed(LocalDate tradeDate, Instant now) {
        return !now.isBefore(tradeDate.atTime(cutoff).atZone(zone).toInstant());
    }

    /** The most recent trading day whose cutoff has already passed at the given instant. */
    public LocalDate latestClosedTradingDay(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, zone);
        if (isTradingDay(today) && cutoffPassed(today, now)) {
            return today;
        }
        return previousTradingDay(today);
    }
}
