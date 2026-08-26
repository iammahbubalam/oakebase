package com.oakebase.organization.internal.service.command;

/** Code and base currency are absent by design — neither is editable. */
public record UpdateOrganizationCommand(
        String name,
        String legalName,
        String bin,
        int fiscalYearStartMonth,
        String timezone) {
}
