package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.repository.PositionRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

/**
 * Decides the trade date an order really gets, independent of the input channel (UI, API, MQ, file): its requested date, moved
 * forward to the first valid trading date that is not earlier than the order's receipt time allows (after the cutoff, on a
 * weekend or on a holiday) and whose daily position has not already been generated (a closed day takes no more orders).
 * The assignment only ever moves an order forward. It is applied at receipt processing, the one step every channel's orders
 * pass through; a channel that creates orders can call {@link #assign} directly.
 */
@Service
public class TradeDateAssignmentService {

    private final TradingCalendarService calendar;
    private final PositionRepository positionRepository;

    public TradeDateAssignmentService(TradingCalendarService calendar, PositionRepository positionRepository) {
        this.calendar = calendar;
        this.positionRepository = positionRepository;
    }

    /** The trade date the order must carry; equal to its current trade date when nothing needs to change. */
    public LocalDate assign(InboundOrderMaster order) {
        LocalDate date = calendar.assignTradeDate(order.receivedAt(), order.tradeDate());
        while (positionRepository.dailyPositionExists(date)) {
            date = calendar.nextTradingDay(date);
        }
        return date;
    }
}
