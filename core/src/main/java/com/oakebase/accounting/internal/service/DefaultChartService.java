package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.internal.domain.FiscalYear;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.domain.StandardChart;
import com.oakebase.accounting.internal.persistence.FiscalYearRepository;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.organization.api.view.OrganizationView;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Gives an organization its {@link StandardChart} and the fiscal year it is currently in (core plan
 * 18, C — owner decision: automatic, no setup step). Called when an organization is created, inside
 * that transaction, and once per organization by the start-up backfill.
 *
 * <p><strong>No permission check, deliberately.</strong> It is system setup, not a caller's
 * command: on creation the caller was already checked by {@code OrganizationService.create} (super
 * admin only), and the backfill runs at start-up with no principal at all (guide §6.1).
 *
 * <p><strong>Idempotent (rule 14), keyed on "has any account".</strong> An organization that
 * already has accounts — built by hand, by an earlier run, or by the backfill — is left exactly as
 * it is, fiscal year included. Not an invariant check (rule 2): it only sets up data, and every
 * posting still validates its own accounts and period synchronously.
 */
@Service
public class DefaultChartService {

    private static final Logger log = LoggerFactory.getLogger(DefaultChartService.class);

    private final LedgerAccountRepository accounts;
    private final FiscalYearRepository years;
    private final OrganizationQuery organizations;

    DefaultChartService(LedgerAccountRepository accounts, FiscalYearRepository years,
                        OrganizationQuery organizations) {
        this.accounts = accounts;
        this.years = years;
        this.organizations = organizations;
    }

    /**
     * Joins the caller's transaction when there is one (organization creation, so both commit or
     * neither does); opens its own otherwise (the backfill, one organization per transaction).
     *
     * @return {@code true} if the chart was created, {@code false} if the organization already had
     *         accounts, is archived, or does not exist
     */
    @Transactional
    public boolean provision(UUID organizationId) {
        Optional<OrganizationView> found = organizations.findById(organizationId)
                .filter(o -> o.status() == LifecycleStatus.ACTIVE);
        if (found.isEmpty() || accounts.existsByOrganizationId(organizationId)) {
            return false;
        }
        OrganizationView organization = found.get();

        // Parents precede children in the template, so each parent's id is known by the time a
        // child needs it.
        Map<String, UUID> idByCode = new HashMap<>();
        for (StandardChart.Line line : StandardChart.LINES) {
            UUID parentId = line.parentCode() == null ? null : idByCode.get(line.parentCode());
            LedgerAccount account = accounts.save(LedgerAccount.create(organizationId,
                    Code.of(line.code()), line.name(), line.type(), line.normalBalance(), parentId,
                    line.postable(), line.role()));
            idByCode.put(line.code(), account.getId());
        }

        LocalDate startsOn = FiscalYear.startContaining(LocalDate.now(organization.timezone()),
                organization.fiscalYearStartMonth());
        if (!years.existsOverlapping(organizationId, startsOn, startsOn.plusYears(1).minusDays(1))) {
            years.save(FiscalYear.open(organizationId, startsOn));
        }
        accounts.flush();
        log.info("standard chart of accounts ({} accounts) and fiscal year from {} created for organization {}",
                StandardChart.LINES.size(), startsOn, organizationId);
        return true;
    }
}
