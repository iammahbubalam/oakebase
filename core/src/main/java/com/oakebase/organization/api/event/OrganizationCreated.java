package com.oakebase.organization.api.event;

import java.util.UUID;

/**
 * A new organization exists (core plan 18, C). Published in-process, inside the creating
 * transaction, so a listener running {@code BEFORE_COMMIT} commits with the organization or not at
 * all. {@code accounting} uses it to give the organization its standard chart and current fiscal
 * year; {@code organization} knows nothing about who listens.
 */
public record OrganizationCreated(UUID organizationId) {
}
