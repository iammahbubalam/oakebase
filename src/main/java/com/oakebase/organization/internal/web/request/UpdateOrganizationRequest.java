package com.oakebase.organization.internal.web.request;

import com.oakebase.shared.validation.ValidZoneId;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Code and base currency are absent: neither is editable once the books exist. */
public record UpdateOrganizationRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 200) String legalName,
        @Size(max = 20) String bin,
        @Min(1) @Max(12) Integer fiscalYearStartMonth,
        @ValidZoneId @Size(max = 50) String timezone) {

    public int fiscalMonthOrDefault() {
        return fiscalYearStartMonth == null ? 7 : fiscalYearStartMonth;
    }

    public String timezoneOrDefault() {
        return timezone == null || timezone.isBlank() ? "Asia/Dhaka" : timezone;
    }
}
