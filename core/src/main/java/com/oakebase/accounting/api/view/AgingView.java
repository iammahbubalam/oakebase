package com.oakebase.accounting.api.view;

import java.util.List;

/**
 * What the parties of one kind owe, or are owed, sliced by how late it is (core plan 43, X3b).
 *
 * <p>A bill is "not yet due" until its due date has passed; a bill with no due date falls due on the day it happened.
 * Column 0 of {@link AgingRowView#buckets()} is not-yet-due, column {@code i} (1..n) is up to {@code edges[i-1]} days past due
 * and over {@code edges[i-2]}, and the last is everything beyond the final edge - two more columns than there are edges.
 *
 * @param edges the days where the columns end, ascending - the organization's setting {@code accounting.aging.bucket_days}
 * @param rows  one per party with something open, ordered by what they owe, most first
 */
public record AgingView(List<Integer> edges, List<AgingRowView> rows) {
}
