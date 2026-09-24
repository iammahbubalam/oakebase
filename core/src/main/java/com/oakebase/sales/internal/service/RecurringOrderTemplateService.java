package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.sales.api.type.RecurringOrderTemplateStatus;
import com.oakebase.sales.internal.domain.DeliverySlotSpec;
import com.oakebase.sales.internal.domain.RecurringOrderTemplate;
import com.oakebase.sales.internal.domain.RecurringOrderTemplateSlot;
import com.oakebase.sales.internal.domain.SalesOrder;
import com.oakebase.sales.internal.permission.SalesPermission;
import com.oakebase.sales.internal.persistence.RecurringOrderTemplateRepository;
import com.oakebase.sales.internal.persistence.SalesOrderRepository;
import com.oakebase.sales.internal.service.command.CreateRecurringOrderTemplateCommand;
import com.oakebase.sales.internal.service.command.DeliverySlotCommand;
import com.oakebase.sales.internal.service.command.PrepareDraftsCommand;
import com.oakebase.sales.internal.service.command.UpdateRecurringOrderTemplateCommand;
import com.oakebase.sales.internal.web.view.DeliverySlotResponse;
import com.oakebase.sales.internal.web.view.DueDeliveryResponse;
import com.oakebase.sales.internal.web.view.PreparedDraftsResponse;
import com.oakebase.sales.internal.web.view.RecurringOrderTemplateResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_EXISTS;
import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_NOT_DUE;
import static com.oakebase.sales.internal.error.SalesError.RECURRING_ORDER_TEMPLATE_NOT_FOUND;
import static com.oakebase.sales.internal.error.SalesError.UOM_INACTIVE;

/**
 * The transaction boundary for {@link RecurringOrderTemplate} — one customer's delivery schedule
 * (plan 16). Editing it is plain mutable master data: no idempotency key (mirrors
 * {@code organization.WarehouseService}/{@code customer.CustomerService}), optimistic concurrency via
 * {@code ETag}/{@code If-Match} instead; status transitions are their own commands, not folded into
 * the field-replacing update.
 *
 * <p>{@link #due} and {@link #prepareDrafts} are the only way a template becomes an order, and only
 * when staff ask: the due list shows who is due on a date, and preparing makes an unpriced DRAFT per
 * chosen customer — never confirmed, never delivered, by this class (CLAUDE.md: no scheduler, no
 * workflow engine). Preparing creates documents, so it carries an {@code Idempotency-Key} (rule 13).
 */
@Service
@Transactional(readOnly = true)
public class RecurringOrderTemplateService {

    private final RecurringOrderTemplateRepository templates;
    private final SalesOrderRepository orders;
    private final SalesOrderService salesOrders;
    private final SalesPriceBook priceBook;
    private final SalesValidation validation;
    private final ProductQuery products;
    private final UomConverter units;
    private final OrganizationQuery organizations;
    private final AuthorizationService authorization;
    private final IdempotencyGuard idempotency;
    private final AuditLog audit;

    RecurringOrderTemplateService(RecurringOrderTemplateRepository templates, SalesOrderRepository orders,
                                  SalesOrderService salesOrders, SalesPriceBook priceBook,
                                  SalesValidation validation, ProductQuery products, UomConverter units,
                                  OrganizationQuery organizations, AuthorizationService authorization,
                                  IdempotencyGuard idempotency, AuditLog audit) {
        this.templates = templates;
        this.orders = orders;
        this.salesOrders = salesOrders;
        this.priceBook = priceBook;
        this.validation = validation;
        this.products = products;
        this.units = units;
        this.organizations = organizations;
        this.authorization = authorization;
        this.idempotency = idempotency;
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
        // One live template per customer (the human, 2026-09-24). The partial unique index is the
        // backstop for two creates racing; this names the ordinary case.
        if (templates.existsByOrganizationIdAndCustomerIdAndStatusNot(command.organizationId(),
                command.customerId(), RecurringOrderTemplateStatus.ARCHIVED)) {
            throw DomainException.conflict(RECURRING_ORDER_TEMPLATE_EXISTS,
                    "customer " + command.customerId() + " already has a delivery template",
                    Map.of("customerId", command.customerId().toString()));
        }
        RecurringOrderTemplate template = RecurringOrderTemplate.create(command.organizationId(),
                command.branchId(), command.warehouseId(), command.customerId(), command.everyNWeeks(),
                command.startsOn(), command.endsOn(), command.memo(),
                slotSpecs(command.organizationId(), command.slots()));
        return toResponse(templates.save(template));
    }

    @Transactional
    public RecurringOrderTemplateResponse update(UUID id, long expectedVersion,
                                                 UpdateRecurringOrderTemplateCommand command) {
        RecurringOrderTemplate template = requireManageable(id);
        template.requireVersion(expectedVersion);
        template.update(command.everyNWeeks(), command.startsOn(), command.endsOn(), command.memo(),
                slotSpecs(template.getOrganizationId(), command.slots()));
        templates.flush();
        return toResponse(template);
    }

    /** Each slot's product active in the organization and its unit convertible for that product —
     *  checked now, so a bad slot is refused when it is typed, not on the morning it falls due. */
    private List<DeliverySlotSpec> slotSpecs(UUID organizationId, List<DeliverySlotCommand> slots) {
        return slots.stream().map(slot -> {
            validation.requireActiveProductInOrg(slot.productId(), organizationId);
            if (!units.existsAndActive(slot.uomId())) {
                throw DomainException.conflict(UOM_INACTIVE,
                        "unit " + slot.uomId() + " does not exist or is archived",
                        Map.of("uomId", slot.uomId().toString()));
            }
            products.baseUomOf(slot.productId()).ifPresent(baseUom ->
                    units.convert(slot.productId(), slot.quantity(), BigDecimal.ZERO, slot.uomId(), baseUom));
            return new DeliverySlotSpec(slot.kind(), slot.weekday(), slot.monthDay(), slot.onDate(),
                    slot.productId(), slot.uomId(), slot.quantity());
        }).toList();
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

    /**
     * One unpriced DRAFT per chosen template for {@code date}, or the live order already prepared
     * for it — pressing twice is harmless. All or nothing: a template not visible is 404, one with
     * nothing due that day is {@code RECURRING_ORDER_TEMPLATE_NOT_DUE}, and either leaves no draft.
     * Templates are locked in id order, so two overlapping prepares queue rather than deadlock.
     */
    @Transactional
    public IdempotentResult<PreparedDraftsResponse> prepareDrafts(String idempotencyKey,
                                                                  PrepareDraftsCommand command) {
        return idempotency.execute("sales.recurringOrderTemplate.prepareDrafts",
                authorization.current().id() + ":" + idempotencyKey, command, 200,
                PreparedDraftsResponse.class, () -> {
                    List<UUID> ids = command.templateIds().stream().distinct().toList();
                    Map<UUID, SalesOrder> prepared = new HashMap<>();
                    for (UUID id : ids.stream().sorted().toList()) {
                        prepared.put(id, prepareOne(id, command.date()));
                    }
                    return new PreparedDraftsResponse(ids.stream().map(prepared::get)
                            .map(SalesOrderService::toResponse).toList());
                });
    }

    private SalesOrder prepareOne(UUID id, LocalDate date) {
        RecurringOrderTemplate template = templates.findForUpdate(id)
                .orElseThrow(() -> DomainException.notFound(RECURRING_ORDER_TEMPLATE_NOT_FOUND,
                        "recurring order template", id));
        requireReadVisible(template, id);
        authorization.require(SalesPermission.SELL, ScopeRef.warehouse(template.getWarehouseId()));
        List<SalesOrder> existing = orders.findLiveScheduled(List.of(id), date);
        if (!existing.isEmpty()) {
            return existing.getFirst();
        }
        List<RecurringOrderTemplateSlot> due = template.slotsDueOn(date);
        if (due.isEmpty()) {
            throw DomainException.conflict(RECURRING_ORDER_TEMPLATE_NOT_DUE,
                    "recurring order template " + id + " has nothing due on " + date,
                    Map.of("templateId", id.toString(), "date", date.toString()));
        }
        return salesOrders.doPrepare(template, date, due);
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

    /**
     * Every customer due a delivery on {@code date}, with the price each line would take on that
     * day and the order already prepared for it, if any — what staff look at before deciding.
     * An organization out of scope reads as empty, like every list here.
     *
     * <p>One price lookup per due line — a price book read, not a load per template (slots and
     * prepared orders are fetched once each for the whole list). Fine at a distributor's few hundred
     * customers; batch it if a due list ever grows past that.
     */
    public List<DueDeliveryResponse> due(UUID organizationId, LocalDate date) {
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(organizationId))) {
            return List.of();
        }
        List<Due> due = templates.findWithSlots(organizationId, RecurringOrderTemplateStatus.ACTIVE).stream()
                .map(template -> new Due(template, template.slotsDueOn(date)))
                .filter(entry -> !entry.slots().isEmpty())
                .sorted(Comparator.comparing(entry -> entry.template().getId()))
                .toList();
        if (due.isEmpty()) {
            return List.of();
        }
        Map<UUID, SalesOrder> preparedByTemplate = orders.findLiveScheduled(
                        due.stream().map(entry -> entry.template().getId()).toList(), date)
                .stream().collect(Collectors.toMap(SalesOrder::getSourceTemplateId, Function.identity()));
        Instant pricedAt = SalesPriceBook.momentOn(date, organizations.timezoneOf(organizationId),
                Instant.now());
        return due.stream()
                .map(entry -> toDue(entry.template(), entry.slots(), date, pricedAt,
                        preparedByTemplate.get(entry.template().getId())))
                .toList();
    }

    private record Due(RecurringOrderTemplate template, List<RecurringOrderTemplateSlot> slots) {
    }

    private DueDeliveryResponse toDue(RecurringOrderTemplate template, List<RecurringOrderTemplateSlot> due,
                                      LocalDate date, Instant pricedAt, SalesOrder prepared) {
        List<DueDeliveryResponse.Line> lines = due.stream().map(slot -> {
            var suggestion = priceBook.suggest(template.getOrganizationId(), template.getCustomerId(),
                    slot.getProductId(), slot.getUomId(), pricedAt);
            return new DueDeliveryResponse.Line(slot.getId(), slot.getProductId(), slot.getUomId(),
                    slot.getQuantity(), suggestion.map(SalesPriceBook.Suggestion::unitPrice).orElse(null),
                    suggestion.map(SalesPriceBook.Suggestion::source).orElse(null));
        }).toList();
        return new DueDeliveryResponse(template.getId(), template.getCustomerId(), template.getBranchId(),
                template.getWarehouseId(), date, lines,
                prepared == null ? null : prepared.getId(),
                prepared == null ? null : prepared.getOrderNo(),
                prepared == null ? null : prepared.getStatus());
    }

    // ---------------------------------------------------------------- helpers

    private RecurringOrderTemplate requireManageable(UUID id) {
        RecurringOrderTemplate template = require(id);
        requireReadVisible(template, id);
        authorization.require(SalesPermission.MANAGE_TEMPLATES,
                ScopeRef.organization(template.getOrganizationId()));
        return template;
    }

    private RecurringOrderTemplate requireRead(UUID id) {
        RecurringOrderTemplate template = require(id);
        requireReadVisible(template, id);
        return template;
    }

    /** Out of scope reads exactly like nonexistent (rule 16), and the denial is audited. */
    private void requireReadVisible(RecurringOrderTemplate template, UUID id) {
        if (!authorization.has(SalesPermission.READ, ScopeRef.organization(template.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(RECURRING_ORDER_TEMPLATE_NOT_FOUND, "recurring order template", id);
        }
    }

    private RecurringOrderTemplate require(UUID id) {
        return templates.findById(id)
                .orElseThrow(() -> DomainException.notFound(RECURRING_ORDER_TEMPLATE_NOT_FOUND,
                        "recurring order template", id));
    }

    private static RecurringOrderTemplateResponse toResponse(RecurringOrderTemplate template) {
        List<DeliverySlotResponse> slots = template.getSlots().stream()
                .map(slot -> new DeliverySlotResponse(slot.getId(), slot.getKind(), slot.getWeekday(),
                        slot.getMonthDay(), slot.getOnDate(), slot.getProductId(), slot.getUomId(),
                        slot.getQuantity()))
                .toList();
        return new RecurringOrderTemplateResponse(template.getId(), template.getOrganizationId(),
                template.getBranchId(), template.getWarehouseId(), template.getCustomerId(),
                template.getEveryNWeeks(), template.getStartsOn(), template.getEndsOn(),
                template.getStatus(), template.getMemo(), slots, template.getCreatedAt(),
                template.getUpdatedAt(), template.getVersion());
    }
}
