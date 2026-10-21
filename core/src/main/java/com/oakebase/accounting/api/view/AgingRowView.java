package com.oakebase.accounting.api.view;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * One party's line in an {@link AgingView}.
 *
 * @param partyId   the customer or supplier
 * @param buckets   bills open, per column - one more than the view's edges plus one (see {@link AgingView})
 * @param unmatched money received or paid that is not yet matched to any bill (advances, overpayments); shown beside the
 *                  buckets, never netted against them
 */
public record AgingRowView(UUID partyId, List<BigDecimal> buckets, BigDecimal unmatched) {

    /** All the bills open for this party. */
    public BigDecimal billsOpen() {
        return buckets.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
