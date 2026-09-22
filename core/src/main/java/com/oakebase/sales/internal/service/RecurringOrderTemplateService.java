package com.oakebase.sales.internal.service;

import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.sales.internal.domain.RecurringOrderTemplate;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.RecurringOrderTemplateRepository;
import com.oakebase.sales.internal.service.command.CreateRecurringOrderTemplateCommand;
import com.oakebase.sales.internal.service.command.UpdateRecurringOrderTemplateCommand;
import com.oakebase.sales.internal.web.response.RecurringOrderTemplateResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_NOT_FOUND;

/**
 * The transaction boundary for {@link RecurringOrderTemplate} — plain mutable master data, not a
 * ledger: no idempotency key (mirrors {@code organization.WarehouseService}/
 * {@code customer.CustomerService}'s own convention for this exact shape of aggregate), optimistic
 * concurrency via {@code ETag}/{@code If-Match} instead. Status transitions are their own command
 * endpoints (rule: "state transitions are commands, not {@code PATCH status}"), not folded into the
 * field-replacing update.
 */
@Service
@Transactional(readOnly = true)
public class RecurringOrderTemplateService {

    private final RecurringOrderTemplateRepository templates;
    private final SalesValidation validation;
    private final AuthorizationService authorization;
    private final AuditLog audit;

    RecurringOrderTemplateService(RecurringOrderTemplateRepository templates,
                                  SalesValidation validation, AuthorizationService authorization,
                                  AuditLog audit) {
        this.templates = templates;
        this.validation = validation;
        this.authorization = authorization;
        this.audit = audit;
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public RecurringOrderTemplateResponse create(CreateRecurringOrderTemplateCommand command) {
        // At the organization: a template that does not exist yet has no scope of its own.
        authorization.require(SalesPermission.MANAGE_TEMPLATES,
                ScopeRef.organization(command.organizationId()));
        validation.requireActiveBranchInOrg(command.branchId(), command.organizationId());
        validation.requireActiveWarehouseInOrg(command.warehouseId(), command.organizationId());
        validation.requireActiveCustomerInOrg(command.customerId(), command.organizationId());
        validation.requireActiveProductInOrg(command.productId(), command.organizationId());

        RecurringOrderTemplate template = RecurringOrderTemplate.create(command.organizationId(),
                command.branchId(), command.warehouseId(), command.customerId(), command.productId(),
                command.uomId(), command.quantity(), command.unitPrice(), command.frequency(),
                command.dayOfWeek(), command.memo());
        return toResponse(templates.save(template));
    }

    @Transactional
    public RecurringOrderTemplateResponse update(UUID id, long expectedVersion,
                                                 UpdateRecurringOrderTemplateCommand command) {
        RecurringOrderTemplate template = requireManageable(id);
        template.requireVersion(expectedVersion);
        template.update(command.quantity(), command.unitPrice(), command.frequency(),
                command.dayOfWeek(), command.memo());
        templates.flush();
        return toResponse(template);
    }

    @Transactional
    public RecurringOrderTemplateResponse pause(UUID id) {
        RecurringOrderTemplate template = requireManageable(id);
        template.pause();
        templates.flush();
        return toResponse(template);
    }

    @Transactional
    public RecurringOrderTemplateResponse resume(UUID id) {
        RecurringOrderTemplate template = requireManageable(id);
        template.resume();
        templates.flush();
        return toResponse(template);
    }

    @Transactional
    public RecurringOrderTemplateResponse archive(UUID id) {
        RecurringOrderTemplate template = requireManageable(id);
        template.archive();
        templates.flush();
        return toResponse(template);
    }

    // ---------------------------------------------------------------- queries

    public RecurringOrderTemplateResponse getById(UUID id) {
        return toResponse(requireRead(id));
    }

    public List<RecurringOrderTemplateResponse> listFor(UUID organizationId, UUID customerId) {
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(organizationId))) {
            return List.of();
        }
        return templates.findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(organizationId, customerId)
                .stream()
                .map(RecurringOrderTemplateService::toResponse)
                .toList();
    }

    // ---------------------------------------------------------------- helpers

    private RecurringOrderTemplate requireManageable(UUID id) {
        RecurringOrderTemplate template = require(id);
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(template.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(RECURRING_ORDER_TEMPLATE_NOT_FOUND, "recurring order template", id);
        }
        authorization.require(SalesPermission.MANAGE_TEMPLATES,
                ScopeRef.organization(template.getOrganizationId()));
        return template;
    }

    private RecurringOrderTemplate requireRead(UUID id) {
        RecurringOrderTemplate template = require(id);
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(template.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(RECURRING_ORDER_TEMPLATE_NOT_FOUND, "recurring order template", id);
        }
        return template;
    }

    private RecurringOrderTemplate require(UUID id) {
        return templates.findById(id)
                .orElseThrow(() -> DomainException.notFound(RECURRING_ORDER_TEMPLATE_NOT_FOUND,
                        "recurring order template", id));
    }

    private static RecurringOrderTemplateResponse toResponse(RecurringOrderTemplate template) {
        return new RecurringOrderTemplateResponse(template.getId(), template.getOrganizationId(),
                template.getBranchId(), template.getWarehouseId(), template.getCustomerId(),
                template.getProductId(), template.getUomId(), template.getQuantity(),
                template.getUnitPrice(), template.getFrequency(), template.getDayOfWeek(),
                template.getStatus(), template.getMemo(), template.getCreatedAt(),
                template.getUpdatedAt(), template.getVersion());
    }
}
