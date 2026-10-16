package com.oakebase.catalog.internal.service;

import com.oakebase.catalog.api.view.CategoryView;
import com.oakebase.catalog.internal.domain.Category;
import com.oakebase.catalog.internal.permission.CatalogPermission;
import com.oakebase.catalog.internal.persistence.CategoryRepository;
import com.oakebase.catalog.internal.service.command.CreateCategoryCommand;
import com.oakebase.catalog.internal.service.command.UpdateCategoryCommand;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.catalog.internal.error.CatalogError.CATEGORY_CODE_TAKEN;
import static com.oakebase.catalog.internal.error.CatalogError.CATEGORY_NOT_FOUND;
import static com.oakebase.catalog.internal.error.CatalogError.CATEGORY_ORGANIZATION_INACTIVE;

/**
 * The transaction boundary for categories. Same shape as {@code LocationService} — organization-
 * scoped master data, no children of its own to guard on archive.
 */
@Service
@Transactional(readOnly = true)
public class CategoryService {

    private final AuthorizationService authorization;
    private final CategoryRepository categories;
    private final OrganizationQuery organizations;

    private final IdempotencyGuard idempotency;

    CategoryService(CategoryRepository categories, OrganizationQuery organizations,
                    AuthorizationService authorization,
                    IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.categories = categories;
        this.organizations = organizations;
    }

    /**
     * Loads and authorizes in one step. There is no {@code CATEGORY} {@code ScopeType} — a category
     * is authorized at its owning organization's scope, and the only way to learn that scope is to
     * read the row. If the row is absent <em>or</em> the caller lacks {@code CATEGORY_READ} at its
     * organization, this throws the same {@code NOT_FOUND} either way (rule 16) — a 403 here would
     * confirm the category exists.
     */
    private Category requireReadable(UUID categoryId) {
        Category category = categories.findById(categoryId)
                .orElseThrow(() -> DomainException.notFound(CATEGORY_NOT_FOUND, "category", categoryId));
        if (!authorization.has(CatalogPermission.CATEGORY_READ,
                ScopeRef.organization(category.getOrganizationId()))) {
            throw DomainException.notFound(CATEGORY_NOT_FOUND, "category", categoryId);
        }
        return category;
    }

    private Category requireManageable(UUID categoryId) {
        Category category = requireReadable(categoryId);
        authorization.require(CatalogPermission.CATEGORY_MANAGE,
                ScopeRef.organization(category.getOrganizationId()));
        return category;
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<CategoryView> create(@Nullable String idempotencyKey, CreateCategoryCommand command) {
        return idempotency.executeOptional("catalog.category.create", idempotencyKey, authorization.current().id(),
                command, 201, CategoryView.class, () -> create(command));
    }

    @Transactional
    public CategoryView create(CreateCategoryCommand command) {
        authorization.require(CatalogPermission.CATEGORY_MANAGE,
                ScopeRef.organization(command.organizationId()));
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());

        Category category = Category.create(command.organizationId(), command.code(),
                command.name(), command.description());

        return toView(categories.save(category));
    }

    @Transactional
    public CategoryView update(UUID id, long expectedVersion, UpdateCategoryCommand command) {
        Category category = requireManageable(id);
        category.requireVersion(expectedVersion);
        category.update(command.name(), command.description());
        categories.flush();
        return toView(category);
    }

    @Transactional
    public CategoryView archive(UUID id) {
        Category category = requireManageable(id);
        category.archive();
        categories.flush();
        return toView(category);
    }

    @Transactional
    public CategoryView activate(UUID id) {
        Category category = requireManageable(id);
        requireActiveOrganization(category.getOrganizationId());
        category.activate();
        categories.flush();
        return toView(category);
    }

    // ---------------------------------------------------------------- queries

    /**
     * Every category here shares one scope — its organization — so there is no partial-visibility
     * case the way {@code LocationService.listFor} has across individual locations: the caller either
     * holds {@code CATEGORY_READ} at this organization, or does not. Empty, not a thrown 403 — a
     * list endpoint answering "nothing" is indistinguishable from "nothing exists yet", which is
     * the same reasoning as a 404 on a direct read (rule 16).
     */
    @Transactional(readOnly = true)
    public CursorPage<CategoryView> listFor(UUID organizationId, String cursor, int limit) {
        if (!authorization.has(CatalogPermission.CATEGORY_READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "categories", 2);
        List<Category> fetched = after == null
                ? categories.firstPage(organizationId, Limit.of(size + 1))
                : categories.pageAfter(organizationId, Cursor.key(after.get(0), Code::of),
                        Cursor.uuid(after.get(1)), Limit.of(size + 1));
        return CursorPage.of(fetched, size, CategoryService::toView,
                last -> Cursor.encode("categories", last.getCode(), last.getId()));
    }

    public CategoryView getById(UUID id) {
        return toView(requireReadable(id));
    }

    /** Used by {@code ProductService} to validate a category reference, within the same module. */
    boolean existsActiveInOrganization(UUID categoryId, UUID organizationId) {
        return categories.existsByIdAndOrganizationIdAndStatus(categoryId, organizationId,
                LifecycleStatus.ACTIVE);
    }

    // ---------------------------------------------------------------- helpers

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsAndActive(organizationId)) {
            throw DomainException.conflict(CATEGORY_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (categories.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(CATEGORY_CODE_TAKEN,
                    "category code " + code + " is already used in this organization",
                    Map.of("code", code.value()));
        }
    }

    private static CategoryView toView(Category category) {
        return new CategoryView(
                category.getId(),
                category.getOrganizationId(),
                category.getCode(),
                category.getName(),
                category.getDescription(),
                category.getStatus(),
                category.getVersion());
    }
}
