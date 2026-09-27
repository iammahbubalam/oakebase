package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.sales.api.type.PriceSource;
import com.oakebase.sales.api.type.SalesOrderStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One customer due a delivery on {@code date} (plan 16): what their template says, each line with
 * the price it would take today-for-that-date, and the order already prepared for it, if any.
 * {@code orderId}/{@code orderNo}/{@code orderStatus} are null until staff prepare one.
 */
public record DueDeliveryResponse(
        UUID templateId, UUID customerId, UUID branchId, UUID warehouseId, LocalDate date,
        List<Line> lines, @Nullable UUID orderId, @Nullable String orderNo, @Nullable SalesOrderStatus orderStatus) {

    /** {@code suggestedUnitPrice}/{@code priceSource} are null when neither the customer nor the
     *  catalog has a price — staff must type one on the draft before it can be confirmed. */
    public record Line(UUID productId, UUID uomId, BigDecimal quantity,
                       @Nullable BigDecimal suggestedUnitPrice, @Nullable PriceSource priceSource) {
    }
}
