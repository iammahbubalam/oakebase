package com.oakebase.organization.internal.web.request;

import com.oakebase.shared.Code;
import com.oakebase.shared.validation.ValidZoneId;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The wire contract for creating an organization.
 *
 * <p>Separate from {@code CreateOrganizationCommand} on purpose. A request is whatever the current
 * API version accepts — it gains optional fields and deprecated ones over time. A command is the
 * minimal set the aggregate needs. Collapsing them makes every API change a domain change, and the
 * service is also driven by tests, by the seed, and later by the ecom channel adapter.
 *
 * <p>Carries no id and no version: the id is in the path, the version is in {@code If-Match}.
 */
public record CreateOrganizationRequest(
        @NotNull Code code,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 200) String legalName,
        @Size(max = 20) String bin,
        @Size(min = 3, max = 3) String baseCurrency,
        @Min(1) @Max(12) Integer fiscalYearStartMonth,
        @ValidZoneId @Size(max = 50) String timezone) {

    /** Defaults for this deployment: Bangladesh, taka, July fiscal year. */
    public String currencyOrDefault() {
        return baseCurrency == null || baseCurrency.isBlank() ? "BDT" : baseCurrency;
    }

    public int fiscalMonthOrDefault() {
        return fiscalYearStartMonth == null ? 7 : fiscalYearStartMonth;
    }

    public String timezoneOrDefault() {
        return timezone == null || timezone.isBlank() ? "Asia/Dhaka" : timezone;
    }
}
