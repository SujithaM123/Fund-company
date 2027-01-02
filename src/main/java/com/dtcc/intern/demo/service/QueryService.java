package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.ConfirmationResponse;
import com.dtcc.intern.demo.dto.DailyPositionResponse;
import com.dtcc.intern.demo.dto.InboxResponse;
import com.dtcc.intern.demo.dto.NavResponse;
import com.dtcc.intern.demo.dto.OrderResponse;
import com.dtcc.intern.demo.dto.OutboxResponse;
import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.dto.PositionResponse;
import com.dtcc.intern.demo.dto.StatusHistoryResponse;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.exception.ResourceNotFoundException;
import com.dtcc.intern.demo.repository.ConfirmedOrderRepository;
import com.dtcc.intern.demo.repository.InboundOrderRepository;
import com.dtcc.intern.demo.repository.MessageInboxRepository;
import com.dtcc.intern.demo.repository.NavRepository;
import com.dtcc.intern.demo.repository.OrderStatusHistoryRepository;
import com.dtcc.intern.demo.repository.OutboxRepository;
import com.dtcc.intern.demo.repository.PositionRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/** Read-only queries behind the GET /api/query endpoints: filtering, pagination bounds and 404 handling. */
@Service
public class QueryService {

    public static final int MAX_PAGE_SIZE = 200;

    private final InboundOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final NavRepository navRepository;
    private final MessageInboxRepository inboxRepository;
    private final OutboxRepository outboxRepository;
    private final ConfirmedOrderRepository confirmedOrderRepository;
    private final PositionRepository positionRepository;

    public QueryService(InboundOrderRepository orderRepository, OrderStatusHistoryRepository historyRepository,
                        NavRepository navRepository, MessageInboxRepository inboxRepository, OutboxRepository outboxRepository,
                        ConfirmedOrderRepository confirmedOrderRepository, PositionRepository positionRepository) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.navRepository = navRepository;
        this.inboxRepository = inboxRepository;
        this.outboxRepository = outboxRepository;
        this.confirmedOrderRepository = confirmedOrderRepository;
        this.positionRepository = positionRepository;
    }

    public PageResponse<OrderResponse> orders(LocalDate date, String status, int page, int size) {
        checkPaging(page, size);
        return orderRepository.findPage(date, status, page, size);
    }

    public OrderResponse order(String referenceId) {
        return orderRepository.findOrderResponse(referenceId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + referenceId));
    }

    public List<StatusHistoryResponse> history(String referenceId) {
        requireOrder(referenceId);
        return historyRepository.findByReferenceId(referenceId).stream().map(StatusHistoryResponse::from).toList();
    }

    /** All NAVs of the date (one per security), or only the given security's. Small by design, so not paged. */
    public List<NavResponse> nav(LocalDate date, String securityId) {
        return navRepository.findForDate(date, securityId).stream().map(NavResponse::from).toList();
    }

    public PageResponse<InboxResponse> inbox(String messageType, String status, int page, int size) {
        checkPaging(page, size);
        return inboxRepository.findPage(messageType, status, page, size);
    }

    public PageResponse<OutboxResponse> outbox(String messageType, String deliveryStatus, int page, int size) {
        checkPaging(page, size);
        return outboxRepository.findPage(messageType, deliveryStatus, page, size).map(OutboxResponse::from);
    }

    /** Confirmed orders with pricing (and exchange destination details); both filters optional. */
    public PageResponse<ConfirmationResponse> confirmedOrders(LocalDate date, String referenceId, int page, int size) {
        checkPaging(page, size);
        return confirmedOrderRepository.findConfirmationPage(date, referenceId, page, size);
    }

    /** Current holdings; both filters optional. */
    public PageResponse<PositionResponse> positions(String distAccId, String securityId, int page, int size) {
        checkPaging(page, size);
        return positionRepository.findPage(distAccId, securityId, page, size).map(PositionResponse::from);
    }

    /** Fund-level daily positions; both filters optional, newest business date first. */
    public PageResponse<DailyPositionResponse> dailyPositions(LocalDate date, String securityId, int page, int size) {
        checkPaging(page, size);
        return positionRepository.findDailyPage(date, securityId, page, size).map(DailyPositionResponse::from);
    }

    private InboundOrderMaster requireOrder(String referenceId) {
        return orderRepository.findMaster(referenceId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + referenceId));
    }

    private static void checkPaging(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("page must be >= 0 and size between 1 and " + MAX_PAGE_SIZE);
        }
    }
}
