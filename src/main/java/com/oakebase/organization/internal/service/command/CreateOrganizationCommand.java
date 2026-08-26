package com.oakebase.organization.internal.service.command;

import com.oakebase.shared.Code;

/**
 * What the domain accepts when creating an organization.
 *
 * <p>Deliberately not the web layer's request DTO. A command is the service's contract; a request
 * is whatever shape the current API version happens to send. Collapsing them would couple the
 * service to HTTP, and the service is also driven by tests, by the seed, and later by the ecom
 * channel adapter.
 *
 * <p>Carries {@link Code} rather than a raw string, so an invalid code fails at the edge and the
 * service never has to re-validate it.
 */
public record CreateOrganizationCommand(
        Code code,
        String name,
        String legalName,
        String bin,
        String baseCurrency,
        int fiscalYearStartMonth,
        String timezone) {
}
