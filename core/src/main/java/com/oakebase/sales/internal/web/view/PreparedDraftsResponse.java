package com.oakebase.sales.internal.web.view;

import java.util.List;

/** The order for each chosen template, in the order asked — newly prepared, or the one already there. */
public record PreparedDraftsResponse(List<SalesOrderResponse> orders) {
}
