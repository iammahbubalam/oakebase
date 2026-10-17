package com.oakebase.sales.internal.service;

import com.oakebase.catalog.api.query.ProductQuery;
import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.ProductSummary;
import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.sales.api.type.RecurringOrderTemplateStatus;
import com.oakebase.sales.internal.domain.DeliverySlot;
import com.oakebase.sales.internal.domain.RecurringOrderTemplate;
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
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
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
 * {@code organization.LocationService}/{@code customer.CustomerService}), optimistic concurrency via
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
    private final SalesLabels labels;

    RecurringOrderTemplateService(RecurringOrderTemplateRepository templates, SalesOrderRepository orders,
                                  SalesOrderService salesOrders, SalesPriceBook priceBook,
                                  SalesValidation validation, ProductQuery products, UomConverter units,
                                  OrganizationQuery organizations, AuthorizationService authorization,
                                  IdempotencyGuard idempotency, AuditLog audit, SalesLabels labels) {
        this.labels = labels;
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

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<RecurringOrderTemplateResponse> create(@Nullable String idempotencyKey, CreateRecurringOrderTemplateCommand command) {
        return idempotency.executeOptional("sales.recurringOrderTemplate.create", idempotencyKey, authorization.current().id(),
                command, 201, RecurringOrderTemplateResponse.class, () -> create(command));
    }

    @Transactional
    public RecurringOrderTemplateResponse create(CreateRecurringOrderTemplateCommand command) {
        // A template belongs to the location that will sell it; an organization grant covers every location.
        authorization.require(SalesPermission.MANAGE_TEMPLATES, ScopeRef.location(command.locationId()));
        validation.requireSellingLocation(command.locationId(), command.organizationId());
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
                command.locationId(), command.customerId(), command.everyNWeeks(),
                command.startsOn(), command.endsOn(), command.memo(),
                slotSpecs(command.organizationId(), command.slots()));
        // saveAndFlush, not save: createdAt/updatedAt are stamped at flush, and the response read them
        // as null before (found by OpenApiTruthIT, plan 19b) — the updates below already flush.
        return toResponse(templates.saveAndFlush(template));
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
    private List<DeliverySlot> slotSpecs(UUID organizationId, List<DeliverySlotCommand> slots) {
        return slots.stream().map(slot -> {
            validation.requireActiveProductInOrg(slot.productId(), organizationId);
            if (!units.existsAndActive(slot.uomId())) {
                throw DomainException.conflict(UOM_INACTIVE,
                        "unit " + slot.uomId() + " does not exist or is archived",
                        Map.of("uomId", slot.uomId().toString()));
            }
            products.baseUomOf(slot.productId()).ifPresent(baseUom ->
                    units.convert(slot.productId(), slot.quantity(), BigDecimal.ZERO, slot.uomId(), baseUom));
            return new DeliverySlot(slot.kind(), slot.weekday(), slot.monthDay(), slot.onDate(),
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
     *
     * <p>Three passes, in this order on purpose (module-auditor): lock every chosen template, in id
     * order; then check each and build its lines; only then take order numbers and save, in
     * organization order. Two
     * overlapping batches therefore meet on the first template lock and queue, and the
     * organization's order-number lock — held to commit, shared with every other sale — is taken
     * only for the short save pass, never while a batch is still waiting on a template.
     */
    @Transactional
    public IdempotentResult<PreparedDraftsResponse> prepareDrafts(String idempotencyKey,
                                                                  PrepareDraftsCommand command) {
        return idempotency.execute("sales.recurringOrderTemplate.prepareDrafts",
                authorization.current().id() + ":" + idempotencyKey, command, 200,
                PreparedDraftsResponse.class, () -> {
                    List<UUID> ids = command.templateIds().stream().distinct().toList();
                    List<RecurringOrderTemplate> locked = ids.stream().sorted().map(this::lockForPrepare).toList();

                    Map<UUID, SalesOrder> byTemplate = new HashMap<>();
                    Map<UUID, SalesOrder> existing = orders.findLiveScheduled(ids, command.date()).stream()
                            .collect(Collectors.toMap(SalesOrder::getSourceTemplateId, Function.identity()));
                    List<SalesOrderService.DraftPlan> plans = new ArrayList<>();
                    for (RecurringOrderTemplate template : locked) {
                        SalesOrder already = existing.get(template.getId());
                        if (already != null) {
                            byTemplate.put(template.getId(), already);
                        } else {
                            plans.add(salesOrders.planDraft(template, command.date(),
                                    requireDue(template, command.date())));
                        }
                    }
                    // Numbered in organization order: each organization has its own order-number lock,
                    // so a batch spanning two must take them in one global order, or two such batches
                    // could each hold one and wait for the other.
                    plans.sort(Comparator.comparing((SalesOrderService.DraftPlan plan) ->
                            plan.template().getOrganizationId()).thenComparing(plan -> plan.template().getId()));
                    for (SalesOrderService.DraftPlan plan : plans) {
                        byTemplate.put(plan.template().getId(), salesOrders.saveDraft(plan));
                    }
                    return new PreparedDraftsResponse(salesOrders.toResponses(
                            ids.stream().map(byTemplate::get).toList()));
                });
    }

    /** Locked, visible (else 404, rule 16) and sellable at its location (else 403). */
    private RecurringOrderTemplate lockForPrepare(UUID id) {
        RecurringOrderTemplate template = templates.findForUpdate(id)
                .orElseThrow(() -> DomainException.notFound(RECURRING_ORDER_TEMPLATE_NOT_FOUND,
                        "recurring order template", id));
        requireReadVisible(template, id);
        authorization.require(SalesPermission.SELL, ScopeRef.location(template.getLocationId()));
        return template;
    }

    private static List<DeliverySlot> requireDue(RecurringOrderTemplate template, LocalDate date) {
        List<DeliverySlot> due = template.slotsDueOn(date);
        if (due.isEmpty()) {
            throw DomainException.conflict(RECURRING_ORDER_TEMPLATE_NOT_DUE,
                    "recurring order template " + template.getId() + " has nothing due on " + date,
                    Map.of("templateId", template.getId().toString(), "date", date.toString()));
        }
        return due;
    }

    // ---------------------------------------------------------------- queries

    public RecurringOrderTemplateResponse getById(UUID id) {
        return toResponse(requireRead(id));
    }

    public CursorPage<RecurringOrderTemplateResponse> listFor(UUID organizationId, UUID customerId,
                                                              String cursor, int limit) {
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "recurring-order-templates", 2);
        List<UUID> ids = after == null
                ? templates.firstPageIds(organizationId, customerId, Limit.of(size + 1))
                : templates.pageIdsAfter(organizationId, customerId, Cursor.instant(after.get(0)),
                        Cursor.uuid(after.get(1)), Limit.of(size + 1));
        Map<UUID, RecurringOrderTemplate> loaded = new HashMap<>();
        templates.findByIdIn(ids).forEach(template -> loaded.put(template.getId(), template));
        // Only the locations the caller may read: a location manager sees their own location's template, an
        // organization grant sees all, anyone else an empty page (a customer has one live template).
        Map<UUID, Boolean> readable = new HashMap<>();
        List<RecurringOrderTemplate> fetched = ids.stream().map(loaded::get)
                .filter(template -> readable.computeIfAbsent(template.getLocationId(),
                        location -> authorization.has(SalesPermission.READ, ScopeRef.location(location))))
                .toList();
        return CursorPage.of(toResponses(fetched), size, response -> response,
                last -> Cursor.encode("recurring-order-templates", last.createdAt(), last.id()));
    }

    /**
     * Every customer due a delivery on {@code date}, with the price each line would take on that
     * day and the order already prepared for it, if any — what staff look at before deciding.
     * An organization out of scope reads as empty, like every list here.
     *
     * <p>Up to three queries per due line — the customer's price, and when there is none the
     * catalog's price and the product's base unit to convert it (templates with their slots, and
     * prepared orders, are one query each for the whole list). Fine at a distributor's few hundred customers; batch it if a due list grows past that.
     */
    public List<DueDeliveryResponse> due(UUID organizationId, LocalDate date) {
        Map<UUID, Boolean> readable = new HashMap<>();
        List<Due> due = templates.findWithSlots(organizationId, RecurringOrderTemplateStatus.ACTIVE).stream()
                .filter(template -> readable.computeIfAbsent(template.getLocationId(),
                        location -> authorization.has(SalesPermission.READ, ScopeRef.location(location))))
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
        SalesLabels.Request request = labels.request().deliveryPoints(organizationId);
        for (Due entry : due) {
            request.customer(entry.template().getCustomerId()).location(entry.template().getLocationId());
            entry.slots().forEach(slot -> request.product(slot.getProductId()).uom(slot.getUomId()));
        }
        SalesLabels.Labels names = request.resolve();
        return due.stream()
                .map(entry -> toDue(entry.template(), entry.slots(), date, pricedAt,
                        preparedByTemplate.get(entry.template().getId()), names))
                .toList();
    }

    private record Due(RecurringOrderTemplate template, List<DeliverySlot> slots) {
    }

    private DueDeliveryResponse toDue(RecurringOrderTemplate template, List<DeliverySlot> due,
                                      LocalDate date, Instant pricedAt, SalesOrder prepared,
                                      SalesLabels.Labels names) {
        List<DueDeliveryResponse.Line> lines = due.stream().map(slot -> {
            var suggestion = priceBook.suggest(template.getOrganizationId(), template.getCustomerId(),
                    slot.getProductId(), slot.getUomId(), pricedAt);
            ProductSummary product = names.product(slot.getProductId());
            return new DueDeliveryResponse.Line(slot.getProductId(), product.code(), product.name(),
                    slot.getUomId(), names.uom(slot.getUomId()).code(), slot.getQuantity(), suggestion.map(SalesPriceBook.Suggestion::unitPrice).orElse(null),
                    suggestion.map(SalesPriceBook.Suggestion::source).orElse(null));
        }).toList();
        CustomerSummary customer = names.customer(template.getCustomerId());
        return new DueDeliveryResponse(template.getId(), template.getCustomerId(), customer.code(), customer.name(),
                names.deliveryPoint(template.getCustomerId()),
                template.getLocationId(), names.location(template.getLocationId()).code(), date, lines,
                prepared == null ? null : prepared.getId(),
                prepared == null ? null : prepared.getOrderNo(),
                prepared == null ? null : prepared.getStatus());
    }

    // ---------------------------------------------------------------- helpers

    private RecurringOrderTemplate requireManageable(UUID id) {
        RecurringOrderTemplate template = require(id);
        requireReadVisible(template, id);
        authorization.require(SalesPermission.MANAGE_TEMPLATES, ScopeRef.location(template.getLocationId()));
        return template;
    }

    private RecurringOrderTemplate requireRead(UUID id) {
        RecurringOrderTemplate template = require(id);
        requireReadVisible(template, id);
        return template;
    }

    /** Out of scope reads exactly like nonexistent (rule 16), and the denial is audited. */
    private void requireReadVisible(RecurringOrderTemplate template, UUID id) {
        if (!authorization.has(SalesPermission.READ, ScopeRef.location(template.getLocationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id,
                    Map.of("permission", SalesPermission.READ.code(),
                            "scopeType", "LOCATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(RECURRING_ORDER_TEMPLATE_NOT_FOUND, "recurring order template", id);
        }
    }

    private RecurringOrderTemplate require(UUID id) {
        return templates.findById(id)
                .orElseThrow(() -> DomainException.notFound(RECURRING_ORDER_TEMPLATE_NOT_FOUND,
                        "recurring order template", id));
    }

    private RecurringOrderTemplateResponse toResponse(RecurringOrderTemplate template) {
        return toResponses(List.of(template)).getFirst();
    }

    /** Codes and names for a whole page at once — one lookup per referenced type (core plan 19b). */
    private List<RecurringOrderTemplateResponse> toResponses(List<RecurringOrderTemplate> page) {
        SalesLabels.Request request = labels.request();
        for (RecurringOrderTemplate template : page) {
            request.location(template.getLocationId()).customer(template.getCustomerId());
            template.getSlots().forEach(slot -> request.product(slot.getProductId()).uom(slot.getUomId()));
        }
        SalesLabels.Labels names = request.resolve();
        return page.stream().map(template -> {
            List<DeliverySlotResponse> slots = template.getSlots().stream().map(slot -> {
                ProductSummary product = names.product(slot.getProductId());
                return new DeliverySlotResponse(slot.getKind(), slot.getWeekday(), slot.getMonthDay(),
                        slot.getOnDate(), slot.getProductId(), product.code(), product.name(), slot.getUomId(),
                        names.uom(slot.getUomId()).code(), slot.getQuantity());
            }).toList();
            CustomerSummary customer = names.customer(template.getCustomerId());
            return new RecurringOrderTemplateResponse(template.getId(), template.getOrganizationId(),
                    template.getLocationId(), names.location(template.getLocationId()).code(),
                    template.getCustomerId(), customer.code(),
                    customer.name(), template.getEveryNWeeks(), template.getStartsOn(), template.getEndsOn(),
                    template.getStatus(), template.getMemo(), slots, template.getCreatedAt(),
                    template.getUpdatedAt(), template.getVersion());
        }).toList();
    }
}
