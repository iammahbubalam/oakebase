/**
 * <strong>shared.rule</strong> - dependency-free decision logic (architecture 04, E4).
 *
 * <p>Pure Java: no Spring, no persistence, no {@code DomainException}. A module builds a {@link
 * com.oakebase.shared.rule.DecisionTable} from its own stored rows, asks it which row applies to a context,
 * and keeps the meaning of the outcome to itself.
 */
package com.oakebase.shared.rule;
