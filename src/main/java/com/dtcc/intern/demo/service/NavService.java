package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.config.NavBootstrapProperties;
import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.entity.Nav;
import com.dtcc.intern.demo.entity.Security;
import com.dtcc.intern.demo.repository.MasterDataRepository;
import com.dtcc.intern.demo.repository.NavRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * NAV simulation: one NAV per security and trading date, never overwritten.
 * Current NAV = previous trading day's NAV x (1 + random change in [-fluctuation, +fluctuation]).
 * The trading calendar is weekdays only for this simulation; a holiday calendar can replace
 * {@link #isTradingDay} later.
 */
@Service
public class NavService {

    private static final int NAV_SCALE = 6;

    private final NavRepository navRepository;
    private final MasterDataRepository masterDataRepository;
    private final BigDecimal defaultFluctuation;
    private final NavBootstrapProperties bootstrapPrices;

    public NavService(NavRepository navRepository, MasterDataRepository masterDataRepository,
                      @Value("${fc.nav.fluctuation:0.10}") BigDecimal defaultFluctuation,
                      NavBootstrapProperties bootstrapPrices) {
        this.bootstrapPrices = bootstrapPrices;
        this.navRepository = navRepository;
        this.masterDataRepository = masterDataRepository;
        this.defaultFluctuation = defaultFluctuation;
    }

    public static boolean isTradingDay(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY;
    }

    public static LocalDate previousTradingDay(LocalDate date) {
        LocalDate previous = date.minusDays(1);
        while (!isTradingDay(previous)) {
            previous = previous.minusDays(1);
        }
        return previous;
    }

    public Optional<Nav> findNav(String securityId, LocalDate date) {
        return navRepository.findNav(securityId, date);
    }

    /**
     * Explicit manual operation: creates the previous trading day's demo NAV for each active
     * security that has none. Never overwrites an existing NAV; the scheduler never calls this.
     */
    public PhaseResult bootstrapPreviousDay(LocalDate currentDate) {
        requireTradingDay(currentDate);
        LocalDate previousDate = previousTradingDay(currentDate);
        int created = 0;
        int existing = 0;
        for (Security security : masterDataRepository.findAllActiveSecurities()) {
            BigDecimal price = bootstrapPrices.priceFor(security.securityId());
            if (navRepository.insertIfAbsent(security.securityId(), previousDate, price.setScale(NAV_SCALE, RoundingMode.HALF_UP))) {
                created++;
            } else {
                existing++;
            }
        }
        return new PhaseResult("NAV_BOOTSTRAP", currentDate, PhaseResult.COMPLETED,
                Map.of("created", created, "alreadyExisting", existing),
                List.of(created + " bootstrap NAV(s) created for previous trading day " + previousDate));
    }

    /**
     * Generates NAV for every active security that has none for the date. A security without a
     * previous-trading-day NAV is skipped and reported (its orders stay WAITING_FOR_NAV); the
     * others are still generated. Each NAV is inserted individually, so repeated or concurrent
     * runs never overwrite or duplicate a posted NAV.
     */
    public PhaseResult generateNav(LocalDate date, BigDecimal fluctuation, Long seed) {
        requireTradingDay(date);
        BigDecimal effective = fluctuation != null ? fluctuation : defaultFluctuation;
        if (effective.signum() < 0 || effective.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("Fluctuation must be >= 0 and < 1 (0.10 = +/-10%), got " + effective);
        }
        Random random = seed != null ? new Random(seed) : new Random();
        LocalDate previousDate = previousTradingDay(date);

        int generated = 0;
        int alreadyExisting = 0;
        int skipped = 0;
        List<String> messages = new ArrayList<>();
        for (Security security : masterDataRepository.findAllActiveSecurities()) {
            String id = security.securityId();
            if (navRepository.findNav(id, date).isPresent()) {
                alreadyExisting++;
                continue;
            }
            Optional<Nav> previous = navRepository.findNav(id, previousDate);
            if (previous.isEmpty()) {
                skipped++;
                messages.add("Skipped " + id + ": no NAV for previous trading day " + previousDate + "; its orders stay WAITING_FOR_NAV");
                continue;
            }
            BigDecimal randomUnit = BigDecimal.valueOf((random.nextDouble() * 2.0) - 1.0);
            BigDecimal factor = BigDecimal.ONE.add(effective.multiply(randomUnit));
            BigDecimal value = previous.get().navValue().multiply(factor).setScale(NAV_SCALE, RoundingMode.HALF_UP);
            if (value.signum() <= 0) {
                skipped++;
                messages.add("Skipped " + id + ": simulated NAV rounded to zero or below");
                continue;
            }
            if (navRepository.insertIfAbsent(id, date, value)) {
                generated++;
            } else {
                alreadyExisting++;
            }
        }
        messages.add(0, generated + " NAV(s) generated for " + date + " (fluctuation +/-" + effective + ")");
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("generated", generated);
        counts.put("alreadyExisting", alreadyExisting);
        counts.put("skippedMissingPreviousNav", skipped);
        return new PhaseResult("NAV", date, PhaseResult.COMPLETED, counts, messages);
    }

    private static void requireTradingDay(LocalDate date) {
        if (!isTradingDay(date)) {
            throw new IllegalArgumentException(date + " is not a trading day (weekday-only calendar)");
        }
    }
}
