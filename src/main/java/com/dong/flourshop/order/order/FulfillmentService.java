package com.dong.flourshop.order.order;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.infrastructure.messaging.TradeEvents;
import com.dong.flourshop.inventory.reservation.ReservationQueries;
import com.dong.flourshop.inventory.reservation.ReservationViews;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;

/**
 * 发货履约与确认收货：直接调用 inventory.ReservationQueries 校验已确认可售未过期批次。
 */
@Service
public class FulfillmentService {
    private final OrderStore orders;
    private final FulfillmentStore fulfillment;
    private final ReservationQueries inventory;
    private final TransactionTemplate writes;

    public FulfillmentService(OrderStore orders, FulfillmentStore fulfillment,
                              ReservationQueries inventory, PlatformTransactionManager transactions) {
        this.orders = orders;
        this.fulfillment = fulfillment;
        this.inventory = inventory;
        this.writes = new TransactionTemplate(transactions);
        this.writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public AdminDetail detail(String orderNo) {
        validateNumber(orderNo);
        var order = OrderService.database(() -> requireOrder(orderNo));
        var allocation = "PAID".equals(order.orderStatus()) && "CONFIRMED".equals(order.inventoryStatus())
                ? loadAllocation(orderNo) : null;
        return new AdminDetail(order, allocation);
    }

    @BizLog(action = "ORDER_SHIP", bizId = "#p0")
    public ShipmentResult ship(String orderNo, long actor, String key, String carrier, String tracking) {
        validateNumber(orderNo);
        if (carrier == null || !carrier.matches("[A-Z0-9_-]{1,30}")
                || tracking == null || !tracking.matches("[A-Za-z0-9_-]{1,100}")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        var command = new ShipCommand(orderNo, actor, key, sha256(carrier + "/" + tracking), carrier, tracking);
        var previous = commitShipment(command, null);
        if (previous != null) {
            return previous;
        }
        ReservationViews.Allocation allocation = loadAllocation(orderNo);
        return commitShipment(command, allocation);
    }

    @BizLog(action = "ORDER_RECEIVE", bizId = "#p0")
    public Receipt receive(String orderNo, long owner) {
        validateNumber(orderNo);
        return OrderService.database(() -> writes.execute(transaction -> {
            var order = fulfillment.lock(orderNo, owner);
            if (order == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND);
            }
            if ("COMPLETED".equals(order.status()) && order.receivedAt() != null) {
                return new Receipt(orderNo, true, order.receivedAt());
            }
            if (!"SHIPPED".equals(order.status())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT);
            }
            return new Receipt(orderNo, true, fulfillment.receive(orderNo));
        }));
    }

    private ShipmentResult commitShipment(ShipCommand command, ReservationViews.Allocation allocation) {
        return OrderService.database(() -> writes.execute(transaction -> {
            String orderNo = command.orderNo();
            var state = fulfillment.lock(orderNo, null);
            if (state == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND);
            }
            if ("SHIPPED".equals(state.status()) || "COMPLETED".equals(state.status())) {
                var order = requireOrder(orderNo);
                var hash = fulfillment.shipmentRequest(orderNo, command.actor(), command.key());
                if (hash == null) {
                    fulfillment.bindRequest(orderNo, command.actor(), command.key(), command.hash());
                } else if (!hash.equals(command.hash())) {
                    throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT);
                }
                return new ShipmentResult(false, order);
            }
            if (!"PAID".equals(state.status()) || !"CONFIRMED".equals(state.inventory())
                    || !"SUCCEEDED".equals(state.payment())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT);
            }
            if (allocation == null) {
                return null;
            }
            LocalDate today = LocalDate.now(OrderStore.BUSINESS_ZONE);
            if (!allocation.shippable() || !"CONFIRMED".equals(allocation.reservationState())
                    || allocation.allocations().isEmpty()
                    || allocation.allocations().stream().anyMatch(batch ->
                            !"SELLABLE".equals(batch.qualityStatus()) || !batch.expiresOn().isAfter(today))) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT);
            }
            var batches = allocation.allocations().stream()
                    .map(b -> new OrderView.BatchAllocation(b.skuId(), b.batchId(), b.batchNo(),
                            b.quantity(), b.expiresOn(), b.qualityStatus()))
                    .toList();
            verifyQuantities(requireOrder(orderNo), batches);
            fulfillment.ship(orderNo, command.carrier(), command.tracking(), batches);
            fulfillment.bindRequest(orderNo, command.actor(), command.key(), command.hash());
            return new ShipmentResult(true, requireOrder(orderNo));
        }));
    }

    private ReservationViews.Allocation loadAllocation(String orderNo) {
        return inventory.allocation(orderNo);
    }

    private OrderView requireOrder(String orderNo) {
        var order = orders.adminDetail(orderNo);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return order.view();
    }

    private static void verifyQuantities(OrderView order, List<OrderView.BatchAllocation> allocations) {
        var expected = new HashMap<String, Integer>();
        var allocated = new HashMap<String, Integer>();
        order.items().forEach(line -> expected.put(line.skuId(), line.quantity()));
        allocations.forEach(batch -> allocated.merge(batch.skuId(), batch.quantity(), Integer::sum));
        if (!allocated.equals(expected)) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }
    }

    private static void validateNumber(String orderNo) {
        if (!TradeEvents.validOrderNo(orderNo)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private record ShipCommand(String orderNo, long actor, String key, String hash, String carrier, String tracking) { }

    public record ShipmentResult(boolean created, OrderView order) { }

    public record AdminDetail(@JsonUnwrapped OrderView order,
                              @JsonInclude(JsonInclude.Include.NON_NULL) ReservationViews.Allocation allocation) { }

    public record Receipt(String orderNo, boolean received, OffsetDateTime receivedAt) { }
}
