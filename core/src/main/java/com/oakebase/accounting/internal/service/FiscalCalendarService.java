package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.view.FiscalPeriodView;
import com.oakebase.accounting.api.view.FiscalYearView;
import com.oakebase.accounting.internal.domain.FiscalPeriod;
import com.oakebase.accounting.internal.domain.FiscalYear;
import com.oakebase.accounting.internal.permission.AccountingPermission;
import com.oakebase.accounting.internal.persistence.FiscalPeriodRepository;
import com.oakebase.accounting.internal.persistence.FiscalYearRepository;
import com.oakebase.accounting.internal.service.command.CreateFiscalYearCommand;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.organization.api.view.OrganizationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_ORGANIZATION_INACTIVE;
import static com.oakebase.accounting.internal.error.AccountingError.FISCAL_PERIOD_NOT_FOUND;
import static com.oakebase.accounting.internal.error.AccountingError.FISCAL_YEAR_NOT_FOUND;
import static com.oakebase.accounting.internal.error.AccountingError.FISCAL_YEAR_OVERLAPS;

/**
 * The transaction boundary for the fiscal calendar. Org-scoped, same authorization shape as
 * {@code AccountService} — read-then-manage, 404-not-403 for out-of-scope (rule 16), audit on
 * denial. {@code MANAGE_ACCOUNTS} creates a year; {@code CLOSE_PERIOD} closes and reopens a period.
 */
@Service
@Transactional(readOnly = true)
public class FiscalCalendarService {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final FiscalYearRepository years;
    private final FiscalPeriodRepository periods;
    private final OrganizationQuery organizations;

    private final IdempotencyGuard idempotency;

    FiscalCalendarService(FiscalYearRepository years, FiscalPeriodRepository periods,
                          OrganizationQuery organizations, AuthorizationService authorization,
                          AuditLog audit,
                          IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.years = years;
        this.periods = periods;
        this.organizations = organizations;
        this.authorization = authorization;
        this.audit = audit;
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #createYear} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #createYear}.
     */
    @Transactional
    public IdempotentResult<FiscalYearView> createYear(@Nullable String idempotencyKey, CreateFiscalYearCommand command) {
        return idempotency.executeOptional("accounting.fiscalYear.create", idempotencyKey, authorization.current().id(),
                command, 201, FiscalYearView.class, () -> createYear(command));
    }

    @Transactional
    public FiscalYearView createYear(CreateFiscalYearCommand command) {
        authorization.require(AccountingPermission.MANAGE_ACCOUNTS,
                ScopeRef.organization(command.organizationId()));
        OrganizationView organization = requireActiveOrganization(command.organizationId());

        LocalDate startsOn = command.startsOn() != null
                ? command.startsOn()
                : defaultStart(organization);
        LocalDate endsOn = startsOn.plusYears(1).minusDays(1);
        if (years.existsOverlapping(command.organizationId(), startsOn, endsOn)) {
            throw domainOverlapError(startsOn, endsOn);
        }
        try {
            return toView(years.saveAndFlush(FiscalYear.open(command.organizationId(), startsOn)));
        } catch (DataIntegrityViolationException e) {
            // The check above is read-then-write with no lock; two concurrent creates can both
            // pass it. fiscal_year_no_overlap (a GiST exclusion constraint) is the database twin —
            // translate the loser's generic constraint violation into the same clean
            // FISCAL_YEAR_OVERLAPS the proactive check gives the common case.
            String message = e.getMostSpecificCause().getMessage();
            if (message != null
                    && (message.contains("fiscal_year_no_overlap") || message.contains("fiscal_year_label_unique"))) {
                throw domainOverlapError(startsOn, endsOn);
            }
            throw e;
        }
    }

    private static DomainException domainOverlapError(LocalDate startsOn, LocalDate endsOn) {
        return DomainException.conflict(FISCAL_YEAR_OVERLAPS,
                "a fiscal year already covers part of " + startsOn + " to " + endsOn,
                Map.of("startsOn", startsOn.toString(), "endsOn", endsOn.toString()));
    }

    @Transactional
    public FiscalPeriodView closePeriod(UUID periodId) {
        FiscalPeriod period = requireClosablePeriod(periodId);
        // Phase 4 must add: refuse if any purchasing/sales document dated in this period is still
        // unposted (ACCOUNTING.PERIOD_HAS_UNPOSTED_DOCUMENTS). The query needs those modules'
        // tables; the code and the check point are defined here, same as plan 09's deferred
        // "archive a warehouse holding stock".
        period.close(authorization.current().id());
        periods.flush();
        return toView(period);
    }

    @Transactional
    public FiscalPeriodView reopenPeriod(UUID periodId) {
        FiscalPeriod period = requireClosablePeriod(periodId);
        period.reopen();
        periods.flush();
        audit.record("ACCOUNTING.PERIOD_REOPENED", "FISCAL_PERIOD", periodId, Map.of(
                "principal", authorization.current().id().toString()));
        return toView(period);
    }

    // ---------------------------------------------------------------- queries

    @Transactional(readOnly = true)
    public List<FiscalYearView> listYears(UUID organizationId) {
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            return List.of();
        }
        return years.findByOrganizationIdOrderByStartsOnAsc(organizationId).stream()
                .map(FiscalCalendarService::toView)
                .toList();
    }

    public FiscalYearView getYear(UUID id) {
        FiscalYear year = years.findById(id)
                .orElseThrow(() -> DomainException.notFound(FISCAL_YEAR_NOT_FOUND, "fiscal year", id));
        if (!authorization.has(AccountingPermission.READ,
                ScopeRef.organization(year.getOrganizationId()))) {
            recordDenial("FISCAL_YEAR", id, AccountingPermission.READ.code());
            throw DomainException.notFound(FISCAL_YEAR_NOT_FOUND, "fiscal year", id);
        }
        return toView(year);
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Loads a period and authorizes {@code CLOSE_PERIOD} on its organization. Absent <em>or</em>
     * out-of-scope both raise {@code FISCAL_PERIOD_NOT_FOUND} (rule 16); the denial is audited.
     */
    private FiscalPeriod requireClosablePeriod(UUID periodId) {
        UUID organizationId = periods.findOrganizationIdById(periodId)
                .orElseThrow(() -> DomainException.notFound(
                        FISCAL_PERIOD_NOT_FOUND, "fiscal period", periodId));
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            // READ is the check that just failed — record that, not CLOSE_PERIOD (checked next,
            // and only reached if this one passes). Getting this wrong misleads whoever reads
            // SECURITY.PERMISSION_DENIED later into investigating the wrong permission.
            recordDenial("FISCAL_PERIOD", periodId, AccountingPermission.READ.code());
            throw DomainException.notFound(FISCAL_PERIOD_NOT_FOUND, "fiscal period", periodId);
        }
        authorization.require(AccountingPermission.CLOSE_PERIOD, ScopeRef.organization(organizationId));
        return periods.findById(periodId)
                .orElseThrow(() -> DomainException.notFound(
                        FISCAL_PERIOD_NOT_FOUND, "fiscal period", periodId));
    }

    private OrganizationView requireActiveOrganization(UUID organizationId) {
        return organizations.findById(organizationId)
                .filter(o -> o.status() == LifecycleStatus.ACTIVE)
                .orElseThrow(() -> DomainException.conflict(ACCOUNT_ORGANIZATION_INACTIVE,
                        "organization " + organizationId + " does not exist or is archived",
                        Map.of("organizationId", organizationId.toString())));
    }

    /** First of the org's fiscal start month, for whichever year currently contains today. */
    private LocalDate defaultStart(OrganizationView organization) {
        return FiscalYear.startContaining(LocalDate.now(organization.timezone()),
                organization.fiscalYearStartMonth());
    }

    private void recordDenial(String entityType, UUID entityId, String permission) {
        audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", entityId, Map.of(
                "permission", permission,
                "scopeType", "ORGANIZATION",
                "entityType", entityType,
                "principal", authorization.current().id().toString()));
    }

    private static FiscalYearView toView(FiscalYear year) {
        return new FiscalYearView(
                year.getId(),
                year.getOrganizationId(),
                year.getLabel(),
                year.getStartsOn(),
                year.getEndsOn(),
                year.getStatus(),
                year.getVersion(),
                year.getPeriods().stream().map(FiscalCalendarService::toView).toList());
    }

    private static FiscalPeriodView toView(FiscalPeriod period) {
        return new FiscalPeriodView(
                period.getId(),
                period.getFiscalYear().getId(),
                period.getPeriodNo(),
                period.getStartsOn(),
                period.getEndsOn(),
                period.getStatus(),
                period.getClosedAt(),
                period.getClosedBy(),
                period.getVersion());
    }
}
