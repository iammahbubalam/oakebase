package com.oakebase.accounting.internal.settings;

import com.oakebase.accounting.internal.permission.AccountingPermission;
import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.api.settings.SettingType;

import java.util.List;

/**
 * What an organization may configure about how its books read (core plan 42 / 43). Declared here, next to the accounting
 * permissions, because the module that owns the concept owns the knob; the platform stores, validates and audits the values.
 */
public final class AccountingSettings {

    /**
     * Where the aging buckets end, in days past due: {@code [30, 60, 90]} gives "not yet due", "1-30", "31-60", "61-90" and
     * "over 90". Read when a report is run and never stored with it, so changing it re-slices every aging from now on and
     * rewrites nothing.
     */
    public static final SettingDefinition<List<Integer>> AGING_BUCKET_DAYS = SettingDefinition.of(
                    "accounting.aging.bucket_days", SettingType.listOf(SettingType.integer(1, 3650), 1, 6), List.of(30, 60, 90))
            .group("Receivables and payables").label("Aging buckets (days past due)")
            .help("Where the aging columns end. 30, 60, 90 gives not-yet-due, 1-30, 31-60, 61-90 and over 90 days past due; "
                    + "a business that gives long terms may prefer 30, 60, 90, 180, 365. Changing it re-slices every aging "
                    + "from now on; nothing recorded is touched.")
            .scopes(ScopeType.ORGANIZATION)
            .permissions(AccountingPermission.READ, AccountingPermission.MANAGE_ACCOUNTS)
            .build();

    private AccountingSettings() {
    }
}
