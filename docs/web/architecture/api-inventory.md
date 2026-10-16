# API inventory — what the backend offers the web app

**Regenerated 2026-09-28** after core plans 18 and 19 (backend commit `953c775`). The tables are
written by `web/scripts/api-inventory.py` (`pnpm api:inventory`; `pnpm api:inventory:check` fails
when they are stale): it joins the backend's OpenAPI spec (`web/src/generated/openapi.json`,
`pnpm gen:api`) with a scan of every `*Controller.java` and the service methods it calls, for the
permission and scope. **If this file and the code disagree, the code wins** — regenerate.

## Summary

|                   |                                                                                                                                                                                                                               |
| ----------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Operations        | **183** in 10 modules; every one has a unique `operationId` and a module tag                                                                                                                                                  |
| Lists             | **26** cursor lists `{items, nextCursor}`; the rest are bounded by a parent (addresses, contacts, conversions, variants, assignments, sessions, fiscal years, organizations, branches, warehouses, statements, trial balance) |
| `Idempotency-Key` | **required** on 25 document writes (428 without it); **accepted** on 22 master-data creates                                                                                                                                   |
| `If-Match`        | **required** on 17 master-data `PUT`s (428 without it, 412 when stale)                                                                                                                                                        |
| Truth check       | 2026-09-28: every `GET` (68) called against the demo company on a running backend; **1 626 JSON values compared with the schema — 1 mismatch** (G-1 below)                                                                    |

## Conventions the whole API follows (verified)

| Topic               | What the backend does                                                                                                                                                                                                                                                                                                                  |
| ------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Base path, commands | `/api/v1/…`; state changes are `POST /{id}/<verb>`, never `PATCH status`                                                                                                                                                                                                                                                               |
| Auth                | `Authorization: Bearer <access JWT>` (15 min). Refresh tokens rotate; a just-rotated token may be retried for **30 s** from the same device while its successor is unused (plan 19f.2) — reuse after that still revokes the family. `X-Device-Id` on login/refresh                                                                     |
| Who am I            | `GET /api/v1/me` → `{id, type, displayName, superAdmin, organization:{id, code, name}, grants[], permissions[]}`                                                                                                                                                                                                                       |
| Errors              | one `ErrorResponse {code, message, correlationId, timestamp, details[]}` documented on every operation for 400, 401, 403, 404, 409, 412, 422, 428, 429, 500, 503                                                                                                                                                                       |
| Status codes        | creates `201`, commands `200`, empty bodies `204` — as documented                                                                                                                                                                                                                                                                      |
| Nullability         | OpenAPI **3.1**: nullable fields are `type: [T, "null"]`, always-present fields are `required` — the generated types say `string \| null` where the backend can send `null`                                                                                                                                                            |
| Money / quantity    | **decimal strings** (`"375.0000"`, `type: string, format: decimal`, pattern `^-?[0-9]+(\.[0-9]+)?$`); requests accept string or number (plan 19f.1)                                                                                                                                                                                    |
| Names               | documents carry `customerCode/Name`, `supplierCode/Name`, `warehouseCode`, `branchCode`; lines `productCode/Name`, `uomCode`; assignments `roleCode/Name`, `scopeCode/Name` — resolved in batches by the backend                                                                                                                       |
| Search              | `?q=` on products, customers, suppliers (code prefix or name contains, case-insensitive)                                                                                                                                                                                                                                               |
| Warehouse staff     | sales orders, deliveries, goods receipts, direct purchases are readable with `READ` at the **document's warehouse**; their lists take `?warehouseId=`. Purchase orders: `READ` at any warehouse of the organization. Money documents (invoices, receipts, payments, statements, prices, templates) stay organization-only (plan 19f.3) |
| Out of scope        | 404 with the same code as a missing id; lists out of scope return an empty page                                                                                                                                                                                                                                                        |
| Pagination          | `?cursor=&limit=` (50 default, 200 max); opaque cursor; foreign/garbled → 400 `COMMON.INVALID_CURSOR`; no total count                                                                                                                                                                                                                  |
| Correlation         | `X-Correlation-Id` accepted and returned; also in every error body                                                                                                                                                                                                                                                                     |

## Open gaps

| #   | Finding                                                                  | Evidence                                                               | Effect                                                                                        |
| --- | ------------------------------------------------------------------------ | ---------------------------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| G-1 | `AccountBalanceView.asOf` is `null` at runtime but not declared nullable | truth check, `GET /api/v1/ledger/accounts/{id}/balance` without `asOf` | Only field in 1 626 that lies. Mapper treats it as nullable; carried to the backend as Q-B10. |

**Closed by core plans 18 and 19 (2026-09-27/28)** — the gaps the Phase 1 audit found: document
lists (18e), one cursor shape everywhere (18d), OpenAPI truth — nullability, statuses, errors,
headers, operationIds (18f/18g), `/me` organization (Q-B01), names without N+1 (Q-B07), search
(Q-B04), stock on hand per warehouse (Q-B05), idempotent master-data creates (Q-B03), money as
strings (Q-B06), refresh grace window (Q-B09), warehouse-scoped reads.

## Endpoints by module

**Permission @ scope** lists the permission(s) the call checks and every scope it checks them at —
read visibility and the action together (e.g. "`SALES.MANAGE` @ organization or warehouse" means
the order is _readable_ at its warehouse, and _cancelling_ needs `MANAGE` at the organization).
"(filters)" means a list quietly returns only what the caller may see. The exact pairing for a
button is written in the feature's `policies.ts` after reading the service.

<!-- tables:start -->
### identity — sign-in, users, roles, sessions (21)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/users/{accountId}/roles?organizationId*` | `getUsersByAccountIdRoles` | 200 | `array of AssignmentView` | IDENTITY.USER_READ @ organization | — | — |
| POST | `/api/v1/users/{accountId}/roles` | `postUsersByAccountIdRoles` | 200 | `AssignmentView` | IDENTITY.ROLE_ASSIGN | optional | — |
| DELETE | `/api/v1/users/{accountId}/roles/{assignmentId}` | `deleteUsersByAccountIdRolesByAssignmentId` | 204 | `—` | IDENTITY.ROLE_ASSIGN (filters) | — | — |
| POST | `/api/v1/auth/login` | `postAuthLogin` | 200 | `TokenResponse` | public (rate-limited) | — | — |
| POST | `/api/v1/auth/refresh` | `postAuthRefresh` | 200 | `TokenResponse` | public (refresh token) | — | — |
| POST | `/api/v1/auth/logout` | `postAuthLogout` | 204 | `—` | public (refresh token) | — | — |
| GET | `/api/v1/me` | `getMe` | 200 | `MeView` | signed in | — | — |
| GET | `/api/v1/roles?organizationId*&cursor&limit` | `getRoles` | 200 | `CursorPageRoleView` | IDENTITY.ROLE_READ @ organization | — | — |
| GET | `/api/v1/roles/{id}?organizationId*` | `getRolesById` | 200 | `RoleView` | IDENTITY.ROLE_READ @ organization | — | — |
| POST | `/api/v1/roles?organizationId*` | `postRoles` | 201 | `RoleView` | IDENTITY.ROLE_MANAGE, IDENTITY.ROLE_READ @ organization | optional | — |
| PUT | `/api/v1/roles/{id}?organizationId*` | `putRolesById` | 200 | `RoleView` | IDENTITY.ROLE_MANAGE, IDENTITY.ROLE_READ @ organization | — | **required** |
| POST | `/api/v1/roles/{id}/archive?organizationId*` | `postRolesByIdArchive` | 204 | `—` | IDENTITY.ROLE_MANAGE @ organization | — | — |
| GET | `/api/v1/me/sessions` | `getMeSessions` | 200 | `array of SessionView` | signed in | — | — |
| DELETE | `/api/v1/me/sessions/{id}` | `deleteMeSessionsById` | 204 | `—` | signed in | — | — |
| POST | `/api/v1/users/{accountId}/revoke-sessions?organizationId*` | `postUsersByAccountIdRevokeSessions` | 200 | `RevocationView` | IDENTITY.SESSION_REVOKE @ organization | — | — |
| GET | `/api/v1/users?organizationId*&q&cursor&limit` | `getUsers` | 200 | `CursorPageUserView` | IDENTITY.USER_READ @ organization | — | — |
| GET | `/api/v1/users/{id}?organizationId*` | `getUsersById` | 200 | `UserView` | IDENTITY.USER_READ @ organization | — | — |
| POST | `/api/v1/users?organizationId*` | `postUsers` | 201 | `UserView` | IDENTITY.USER_MANAGE @ organization | optional | — |
| POST | `/api/v1/users/{id}/password?organizationId*` | `postUsersByIdPassword` | 204 | `—` | IDENTITY.USER_MANAGE @ organization | — | — |
| POST | `/api/v1/users/{id}/disable?organizationId*` | `postUsersByIdDisable` | 204 | `—` | IDENTITY.USER_MANAGE @ organization | — | — |
| POST | `/api/v1/users/{id}/enable?organizationId*` | `postUsersByIdEnable` | 204 | `—` | IDENTITY.USER_MANAGE @ organization | — | — |

### organization — organizations, branches, warehouses (24)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/organizations/{organizationId}/locations?locationTypeId&capability&parentLocationId&status&q` | `getOrganizationsByOrganizationIdLocations` | 200 | `array of LocationView` | ORGANIZATION.LOCATION_READ, super admin | — | — |
| GET | `/api/v1/locations/{id}` | `getLocationsById` | 200 | `LocationView` | ORGANIZATION.LOCATION_READ (filters) | — | — |
| POST | `/api/v1/locations` | `postLocations` | 201 | `LocationView` | ORGANIZATION.LOCATION_MANAGE, ORGANIZATION.ORG_UNIT_MANAGE | optional | — |
| PUT | `/api/v1/locations/{id}` | `putLocationsById` | 200 | `LocationView` | ORGANIZATION.LOCATION_MANAGE | — | **required** |
| POST | `/api/v1/locations/{id}/archive` | `postLocationsByIdArchive` | 200 | `LocationView` | ORGANIZATION.LOCATION_MANAGE | — | — |
| POST | `/api/v1/locations/{id}/activate` | `postLocationsByIdActivate` | 200 | `LocationView` | ORGANIZATION.LOCATION_MANAGE | — | — |
| GET | `/api/v1/organizations/{organizationId}/location-types` | `getOrganizationsByOrganizationIdLocationTypes` | 200 | `array of LocationTypeView` | ORGANIZATION.LOCATION_READ, super admin | — | — |
| GET | `/api/v1/location-types/{id}` | `getLocationTypesById` | 200 | `LocationTypeView` | ORGANIZATION.LOCATION_READ, super admin | — | — |
| POST | `/api/v1/location-types` | `postLocationTypes` | 201 | `LocationTypeView` | ORGANIZATION.LOCATION_TYPE_MANAGE @ organization | optional | — |
| PUT | `/api/v1/location-types/{id}` | `putLocationTypesById` | 200 | `LocationTypeView` | ORGANIZATION.LOCATION_READ, ORGANIZATION.LOCATION_TYPE_MANAGE, super admin @ organization | — | **required** |
| POST | `/api/v1/location-types/{id}/archive` | `postLocationTypesByIdArchive` | 200 | `LocationTypeView` | ORGANIZATION.LOCATION_READ, ORGANIZATION.LOCATION_TYPE_MANAGE, super admin @ organization | — | — |
| POST | `/api/v1/location-types/{id}/activate` | `postLocationTypesByIdActivate` | 200 | `LocationTypeView` | ORGANIZATION.LOCATION_READ, ORGANIZATION.LOCATION_TYPE_MANAGE, super admin @ organization | — | — |
| GET | `/api/v1/organizations/{organizationId}/org-units` | `getOrganizationsByOrganizationIdOrgUnits` | 200 | `array of OrgUnitView` | super admin @ organization | — | — |
| GET | `/api/v1/org-units/{id}` | `getOrgUnitsById` | 200 | `OrgUnitView` | ORGANIZATION.ORG_UNIT_READ (filters) | — | — |
| POST | `/api/v1/org-units` | `postOrgUnits` | 201 | `OrgUnitView` | ORGANIZATION.ORG_UNIT_MANAGE | optional | — |
| PUT | `/api/v1/org-units/{id}` | `putOrgUnitsById` | 200 | `OrgUnitView` | ORGANIZATION.ORG_UNIT_MANAGE | — | **required** |
| POST | `/api/v1/org-units/{id}/archive` | `postOrgUnitsByIdArchive` | 200 | `OrgUnitView` | ORGANIZATION.ORG_UNIT_MANAGE | — | — |
| POST | `/api/v1/org-units/{id}/activate` | `postOrgUnitsByIdActivate` | 200 | `OrgUnitView` | ORGANIZATION.ORG_UNIT_MANAGE | — | — |
| GET | `/api/v1/organizations` | `getOrganizations` | 200 | `array of OrganizationView` | ORGANIZATION.READ (filters) @ organization | — | — |
| GET | `/api/v1/organizations/{id}` | `getOrganizationsById` | 200 | `OrganizationView` | ORGANIZATION.READ (filters) @ organization | — | — |
| POST | `/api/v1/organizations` | `postOrganizations` | 201 | `OrganizationView` | super admin | optional | — |
| PUT | `/api/v1/organizations/{id}` | `putOrganizationsById` | 200 | `OrganizationView` | ORGANIZATION.MANAGE @ organization | — | **required** |
| POST | `/api/v1/organizations/{id}/archive` | `postOrganizationsByIdArchive` | 200 | `OrganizationView` | ORGANIZATION.MANAGE @ organization | — | — |
| POST | `/api/v1/organizations/{id}/activate` | `postOrganizationsByIdActivate` | 200 | `OrganizationView` | ORGANIZATION.MANAGE @ organization | — | — |

### catalog — products, categories, units, tax codes, prices (26)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/categories?organizationId*&cursor&limit` | `getCategories` | 200 | `CursorPageCategoryView` | CATALOG.CATEGORY_READ (filters) @ organization | — | — |
| GET | `/api/v1/categories/{id}` | `getCategoriesById` | 200 | `CategoryView` | CATALOG.CATEGORY_READ (filters) @ organization | — | — |
| POST | `/api/v1/categories` | `postCategories` | 201 | `CategoryView` | CATALOG.CATEGORY_MANAGE @ organization | optional | — |
| PUT | `/api/v1/categories/{id}` | `putCategoriesById` | 200 | `CategoryView` | CATALOG.CATEGORY_MANAGE @ organization | — | **required** |
| POST | `/api/v1/categories/{id}/archive` | `postCategoriesByIdArchive` | 200 | `CategoryView` | CATALOG.CATEGORY_MANAGE @ organization | — | — |
| POST | `/api/v1/categories/{id}/activate` | `postCategoriesByIdActivate` | 200 | `CategoryView` | CATALOG.CATEGORY_MANAGE @ organization | — | — |
| GET | `/api/v1/products/{productId}/price?organizationId*` | `getProductsByProductIdPrice` | 200 | `PriceView` | CATALOG.PRICE_READ @ organization | — | — |
| PUT | `/api/v1/products/{productId}/price` | `putProductsByProductIdPrice` | 200 | `PriceView` | CATALOG.PRICE_MANAGE @ organization | — | optional |
| GET | `/api/v1/products?organizationId*&q&cursor&limit` | `getProducts` | 200 | `CursorPageProductView` | CATALOG.PRODUCT_READ (filters) @ organization | — | — |
| GET | `/api/v1/products/{id}` | `getProductsById` | 200 | `ProductView` | CATALOG.PRODUCT_READ (filters) @ organization | — | — |
| GET | `/api/v1/products/{id}/variants` | `getProductsByIdVariants` | 200 | `array of ProductView` | CATALOG.PRODUCT_READ (filters) @ organization | — | — |
| POST | `/api/v1/products` | `postProducts` | 201 | `ProductView` | CATALOG.PRODUCT_MANAGE @ organization | optional | — |
| PUT | `/api/v1/products/{id}` | `putProductsById` | 200 | `ProductView` | CATALOG.PRODUCT_MANAGE @ organization | — | **required** |
| POST | `/api/v1/products/{id}/archive` | `postProductsByIdArchive` | 200 | `ProductView` | CATALOG.PRODUCT_MANAGE @ organization | — | — |
| POST | `/api/v1/products/{id}/activate` | `postProductsByIdActivate` | 200 | `ProductView` | CATALOG.PRODUCT_MANAGE @ organization | — | — |
| GET | `/api/v1/tax-codes?cursor&limit` | `getTaxCodes` | 200 | `CursorPageTaxCodeView` | CATALOG.TAX_CODE_READ, super admin (global) | — | — |
| GET | `/api/v1/tax-codes/{id}` | `getTaxCodesById` | 200 | `TaxCodeView` | CATALOG.TAX_CODE_READ, super admin (global) | — | — |
| POST | `/api/v1/tax-codes` | `postTaxCodes` | 201 | `TaxCodeView` | CATALOG.TAX_CODE_MANAGE (global) | optional | — |
| PUT | `/api/v1/tax-codes/{id}` | `putTaxCodesById` | 200 | `TaxCodeView` | CATALOG.TAX_CODE_MANAGE (global) | — | **required** |
| GET | `/api/v1/uoms?cursor&limit` | `getUoms` | 200 | `CursorPageUomView` | CATALOG.UOM_READ, super admin (global) | — | — |
| GET | `/api/v1/uoms/{id}` | `getUomsById` | 200 | `UomView` | CATALOG.UOM_READ, super admin (global) | — | — |
| POST | `/api/v1/uoms` | `postUoms` | 201 | `UomView` | CATALOG.UOM_MANAGE (global) | optional | — |
| PUT | `/api/v1/uoms/{id}` | `putUomsById` | 200 | `UomView` | CATALOG.UOM_MANAGE (global) | — | **required** |
| GET | `/api/v1/products/{productId}/conversions` | `getProductsByProductIdConversions` | 200 | `array of UomConversionView` | CATALOG.PRODUCT_READ (filters) @ organization | — | — |
| POST | `/api/v1/products/{productId}/conversions` | `postProductsByProductIdConversions` | 201 | `UomConversionView` | CATALOG.PRODUCT_MANAGE @ organization | optional | — |
| DELETE | `/api/v1/products/{productId}/conversions/{conversionId}` | `deleteProductsByProductIdConversionsByConversionId` | 204 | `—` | CATALOG.PRODUCT_MANAGE @ organization | — | — |

### customer — customers, addresses, contacts, interactions (23)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/customers/{customerId}/addresses` | `getCustomersByCustomerIdAddresses` | 200 | `array of CustomerAddressView` | CUSTOMER.READ (filters) @ organization | — | — |
| POST | `/api/v1/customers/{customerId}/addresses` | `postCustomersByCustomerIdAddresses` | 201 | `CustomerAddressView` | CUSTOMER.MANAGE @ organization | optional | — |
| PUT | `/api/v1/customers/{customerId}/addresses/{addressId}` | `putCustomersByCustomerIdAddressesByAddressId` | 200 | `CustomerAddressView` | CUSTOMER.MANAGE @ organization | — | **required** |
| DELETE | `/api/v1/customers/{customerId}/addresses/{addressId}` | `deleteCustomersByCustomerIdAddressesByAddressId` | 204 | `—` | CUSTOMER.MANAGE @ organization | — | — |
| GET | `/api/v1/customers/{customerId}/contacts` | `getCustomersByCustomerIdContacts` | 200 | `array of CustomerContactView` | CUSTOMER.READ (filters) @ organization | — | — |
| POST | `/api/v1/customers/{customerId}/contacts` | `postCustomersByCustomerIdContacts` | 201 | `CustomerContactView` | CUSTOMER.MANAGE @ organization | optional | — |
| PUT | `/api/v1/customers/{customerId}/contacts/{contactId}` | `putCustomersByCustomerIdContactsByContactId` | 200 | `CustomerContactView` | CUSTOMER.MANAGE @ organization | — | **required** |
| DELETE | `/api/v1/customers/{customerId}/contacts/{contactId}` | `deleteCustomersByCustomerIdContactsByContactId` | 204 | `—` | CUSTOMER.MANAGE @ organization | — | — |
| GET | `/api/v1/customers?organizationId*&stage&q&cursor&limit` | `getCustomers` | 200 | `CursorPageCustomerView` | CUSTOMER.READ (filters) @ organization | — | — |
| GET | `/api/v1/customers/lookup?organizationId*&phone*` | `getCustomersLookup` | 200 | `CustomerView` | CUSTOMER.READ (filters) @ organization | — | — |
| GET | `/api/v1/customers/{id}` | `getCustomersById` | 200 | `CustomerView` | CUSTOMER.READ (filters) @ organization | — | — |
| POST | `/api/v1/customers` | `postCustomers` | 201 | `CustomerView` | CUSTOMER.MANAGE @ organization | optional | — |
| PUT | `/api/v1/customers/{id}` | `putCustomersById` | 200 | `CustomerView` | CUSTOMER.MANAGE @ organization | — | **required** |
| POST | `/api/v1/customers/{id}/archive` | `postCustomersByIdArchive` | 200 | `CustomerView` | CUSTOMER.MANAGE @ organization | — | — |
| POST | `/api/v1/customers/{id}/activate` | `postCustomersByIdActivate` | 200 | `CustomerView` | CUSTOMER.MANAGE @ organization | — | — |
| POST | `/api/v1/customers/{id}/qualify` | `postCustomersByIdQualify` | 200 | `CustomerView` | CUSTOMER.MANAGE @ organization | — | — |
| POST | `/api/v1/customers/{id}/convert` | `postCustomersByIdConvert` | 200 | `CustomerView` | CUSTOMER.MANAGE @ organization | — | — |
| POST | `/api/v1/customers/{id}/deactivate` | `postCustomersByIdDeactivate` | 200 | `CustomerView` | CUSTOMER.MANAGE @ organization | — | — |
| POST | `/api/v1/customers/{id}/reactivate` | `postCustomersByIdReactivate` | 200 | `CustomerView` | CUSTOMER.MANAGE @ organization | — | — |
| GET | `/api/v1/customers/{customerId}/interactions?cursor&limit` | `getCustomersByCustomerIdInteractions` | 200 | `CursorPageCustomerInteractionView` | CUSTOMER.READ (filters) @ organization | — | — |
| POST | `/api/v1/customers/{customerId}/interactions` | `postCustomersByCustomerIdInteractions` | 201 | `CustomerInteractionView` | CUSTOMER.MANAGE @ organization | optional | — |
| PUT | `/api/v1/customers/{customerId}/interactions/{interactionId}` | `putCustomersByCustomerIdInteractionsByInteractionId` | 200 | `CustomerInteractionView` | CUSTOMER.MANAGE @ organization | — | **required** |
| DELETE | `/api/v1/customers/{customerId}/interactions/{interactionId}` | `deleteCustomersByCustomerIdInteractionsByInteractionId` | 204 | `—` | CUSTOMER.MANAGE @ organization | — | — |

### supplier — suppliers, addresses, contacts (14)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/suppliers/{supplierId}/addresses` | `getSuppliersBySupplierIdAddresses` | 200 | `array of SupplierAddressView` | SUPPLIER.READ (filters) @ organization | — | — |
| POST | `/api/v1/suppliers/{supplierId}/addresses` | `postSuppliersBySupplierIdAddresses` | 201 | `SupplierAddressView` | SUPPLIER.MANAGE @ organization | optional | — |
| PUT | `/api/v1/suppliers/{supplierId}/addresses/{addressId}` | `putSuppliersBySupplierIdAddressesByAddressId` | 200 | `SupplierAddressView` | SUPPLIER.MANAGE @ organization | — | **required** |
| DELETE | `/api/v1/suppliers/{supplierId}/addresses/{addressId}` | `deleteSuppliersBySupplierIdAddressesByAddressId` | 204 | `—` | SUPPLIER.MANAGE @ organization | — | — |
| GET | `/api/v1/suppliers/{supplierId}/contacts` | `getSuppliersBySupplierIdContacts` | 200 | `array of SupplierContactView` | SUPPLIER.READ (filters) @ organization | — | — |
| POST | `/api/v1/suppliers/{supplierId}/contacts` | `postSuppliersBySupplierIdContacts` | 201 | `SupplierContactView` | SUPPLIER.MANAGE @ organization | optional | — |
| PUT | `/api/v1/suppliers/{supplierId}/contacts/{contactId}` | `putSuppliersBySupplierIdContactsByContactId` | 200 | `SupplierContactView` | SUPPLIER.MANAGE @ organization | — | **required** |
| DELETE | `/api/v1/suppliers/{supplierId}/contacts/{contactId}` | `deleteSuppliersBySupplierIdContactsByContactId` | 204 | `—` | SUPPLIER.MANAGE @ organization | — | — |
| GET | `/api/v1/suppliers?organizationId*&q&cursor&limit` | `getSuppliers` | 200 | `CursorPageSupplierView` | SUPPLIER.READ (filters) @ organization | — | — |
| GET | `/api/v1/suppliers/{id}` | `getSuppliersById` | 200 | `SupplierView` | SUPPLIER.READ (filters) @ organization | — | — |
| POST | `/api/v1/suppliers` | `postSuppliers` | 201 | `SupplierView` | SUPPLIER.MANAGE @ organization | optional | — |
| PUT | `/api/v1/suppliers/{id}` | `putSuppliersById` | 200 | `SupplierView` | SUPPLIER.MANAGE @ organization | — | **required** |
| POST | `/api/v1/suppliers/{id}/archive` | `postSuppliersByIdArchive` | 200 | `SupplierView` | SUPPLIER.MANAGE @ organization | — | — |
| POST | `/api/v1/suppliers/{id}/activate` | `postSuppliersByIdActivate` | 200 | `SupplierView` | SUPPLIER.MANAGE @ organization | — | — |

### inventory — stock, batches, adjustments, transfers, reservations (27)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/inventory/batches?productId*&includeInactive&cursor&limit` | `getInventoryBatches` | 200 | `CursorPageBatchView` | INVENTORY.READ (filters) @ organization | — | — |
| GET | `/api/v1/inventory/batches/{id}` | `getInventoryBatchesById` | 200 | `BatchView` | INVENTORY.READ (filters) @ organization | — | — |
| POST | `/api/v1/inventory/batches` | `postInventoryBatches` | 201 | `BatchView` | INVENTORY.ADJUST @ organization | optional | — |
| POST | `/api/v1/inventory/batches/{id}/block` | `postInventoryBatchesByIdBlock` | 200 | `BatchView` | INVENTORY.ADJUST @ organization | — | — |
| POST | `/api/v1/inventory/batches/{id}/activate` | `postInventoryBatchesByIdActivate` | 200 | `BatchView` | INVENTORY.ADJUST @ organization | — | — |
| POST | `/api/v1/inventory/adjustments` | `postInventoryAdjustments` | 201 | `StockMovementView` | INVENTORY.ADJUST | **required** | — |
| POST | `/api/v1/inventory/transfers` | `postInventoryTransfers` | 201 | `TransferResultView` | INVENTORY.TRANSFER_DISPATCH, INVENTORY.TRANSFER_RECEIVE | **required** | — |
| GET | `/api/v1/inventory/balances?locationId*&productId&batchId&includeEmpty&cursor&limit` | `getInventoryBalances` | 200 | `CursorPageStockBalanceListView` | INVENTORY.READ (filters) | — | — |
| GET | `/api/v1/inventory/movements?locationId*&productId&reasonCode&from&to&cursor&limit` | `getInventoryMovements` | 200 | `CursorPageStockMovementListView` | INVENTORY.READ (filters) | — | — |
| GET | `/api/v1/inventory/locations?organizationId*&q` | `getInventoryLocations` | 200 | `array of LocationOptionView` | signed in | — | — |
| GET | `/api/v1/inventory/availability?organizationId*&productId*` | `getInventoryAvailability` | 200 | `array of StockAvailabilityView` | signed in | — | — |
| GET | `/api/v1/inventory/locations/{locationId}/settings` | `getInventoryLocationsByLocationIdSettings` | 200 | `LocationSettingView` | INVENTORY.READ (filters) | — | — |
| PUT | `/api/v1/inventory/locations/{locationId}/settings` | `putInventoryLocationsByLocationIdSettings` | 200 | `LocationSettingView` | INVENTORY.SETTINGS_MANAGE | — | **required** |
| GET | `/api/v1/inventory/reservations?locationId*&productId&status&cursor&limit` | `getInventoryReservations` | 200 | `CursorPageStockReservationView` | INVENTORY.READ (filters) | — | — |
| POST | `/api/v1/stock-counts` | `postStockCounts` | 200 | `StockCountView` | INVENTORY.ADJUST, INVENTORY.COUNT | **required** | — |
| PUT | `/api/v1/stock-counts/{id}/lines` | `putStockCountsByIdLines` | 200 | `StockCountView` | INVENTORY.COUNT | — | **required** |
| POST | `/api/v1/stock-counts/{id}/post` | `postStockCountsByIdPost` | 200 | `StockCountView` | INVENTORY.ADJUST, INVENTORY.COUNT | **required** | — |
| POST | `/api/v1/stock-counts/{id}/cancel` | `postStockCountsByIdCancel` | 200 | `StockCountView` | INVENTORY.COUNT | **required** | — |
| GET | `/api/v1/stock-counts/{id}` | `getStockCountsById` | 200 | `StockCountView` | INVENTORY.ADJUST (filters) | — | — |
| GET | `/api/v1/stock-counts?organizationId*&locationId&status&cursor&limit` | `getStockCounts` | 200 | `CursorPageStockCountView` | INVENTORY.ADJUST (filters) | — | — |
| POST | `/api/v1/stock-transfers` | `postStockTransfers` | 201 | `StockTransferView` | INVENTORY.TRANSFER_DISPATCH, INVENTORY.TRANSFER_REQUEST | **required** | — |
| POST | `/api/v1/stock-transfers/{id}/dispatch` | `postStockTransfersByIdDispatch` | 200 | `StockTransferView` | INVENTORY.READ, INVENTORY.TRANSFER_DISPATCH | **required** | — |
| POST | `/api/v1/stock-transfers/{id}/receive` | `postStockTransfersByIdReceive` | 200 | `StockTransferView` | INVENTORY.READ, INVENTORY.TRANSFER_RECEIVE | **required** | — |
| POST | `/api/v1/stock-transfers/{id}/reject` | `postStockTransfersByIdReject` | 200 | `StockTransferView` | INVENTORY.READ, INVENTORY.TRANSFER_DISPATCH | **required** | — |
| POST | `/api/v1/stock-transfers/{id}/cancel` | `postStockTransfersByIdCancel` | 200 | `StockTransferView` | INVENTORY.READ, INVENTORY.TRANSFER_REQUEST | **required** | — |
| GET | `/api/v1/stock-transfers/{id}` | `getStockTransfersById` | 200 | `StockTransferView` | INVENTORY.READ | — | — |
| GET | `/api/v1/stock-transfers?organizationId*&fromLocationId&toLocationId&status&q&cursor&limit` | `getStockTransfers` | 200 | `CursorPageStockTransferView` | signed in | — | — |

### purchasing — PO → receipt → invoice → payment, direct purchase (20)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| POST | `/api/v1/direct-purchases` | `postDirectPurchases` | 201 | `DirectPurchaseResponse` | PURCHASING.DIRECT_PURCHASE | **required** | — |
| GET | `/api/v1/direct-purchases?organizationId*&locationId&orgUnitId&supplierId&from&to&paymentStatus&cursor&limit` | `getDirectPurchases` | 200 | `CursorPageDirectPurchaseResponse` | signed in | — | — |
| GET | `/api/v1/direct-purchases/{id}` | `getDirectPurchasesById` | 200 | `DirectPurchaseResponse` | PURCHASING.READ | — | — |
| POST | `/api/v1/goods-receipts` | `postGoodsReceipts` | 201 | `GoodsReceiptResponse` | PURCHASING.READ, PURCHASING.RECEIVE | **required** | — |
| POST | `/api/v1/goods-receipts/{id}/reverse` | `postGoodsReceiptsByIdReverse` | 201 | `GoodsReceiptResponse` | PURCHASING.READ, PURCHASING.RECEIVE | **required** | — |
| GET | `/api/v1/goods-receipts?organizationId*&locationId&orgUnitId&supplierId&purchaseOrderId&from&to&invoiceStatus&cursor&limit` | `getGoodsReceipts` | 200 | `CursorPageGoodsReceiptResponse` | signed in | — | — |
| GET | `/api/v1/goods-receipts/{id}` | `getGoodsReceiptsById` | 200 | `GoodsReceiptResponse` | PURCHASING.READ | — | — |
| POST | `/api/v1/purchase-orders` | `postPurchaseOrders` | 201 | `PurchaseOrderResponse` | PURCHASING.MANAGE @ organization | **required** | — |
| POST | `/api/v1/purchase-orders/{id}/approve` | `postPurchaseOrdersByIdApprove` | 200 | `PurchaseOrderResponse` | PURCHASING.APPROVE, PURCHASING.READ @ organization | **required** | — |
| POST | `/api/v1/purchase-orders/{id}/cancel` | `postPurchaseOrdersByIdCancel` | 200 | `PurchaseOrderResponse` | PURCHASING.MANAGE, PURCHASING.READ @ organization | **required** | — |
| POST | `/api/v1/purchase-orders/{id}/close` | `postPurchaseOrdersByIdClose` | 200 | `PurchaseOrderResponse` | PURCHASING.MANAGE, PURCHASING.READ @ organization | **required** | — |
| GET | `/api/v1/purchase-orders/{id}` | `getPurchaseOrdersById` | 200 | `PurchaseOrderResponse` | PURCHASING.READ @ organization | — | — |
| GET | `/api/v1/purchase-orders?organizationId*&status&cursor&limit` | `getPurchaseOrders` | 200 | `CursorPagePurchaseOrderResponse` | PURCHASING.READ (filters) @ organization | — | — |
| POST | `/api/v1/supplier-invoices` | `postSupplierInvoices` | 201 | `SupplierInvoiceResponse` | PURCHASING.INVOICE @ organization | **required** | — |
| GET | `/api/v1/supplier-invoices?organizationId*&supplierId&from&to&paymentStatus&cursor&limit` | `getSupplierInvoices` | 200 | `CursorPageSupplierInvoiceResponse` | PURCHASING.READ (filters) @ organization | — | — |
| GET | `/api/v1/supplier-invoices/{id}` | `getSupplierInvoicesById` | 200 | `SupplierInvoiceResponse` | PURCHASING.READ (filters) @ organization | — | — |
| POST | `/api/v1/supplier-payments` | `postSupplierPayments` | 201 | `SupplierPaymentResponse` | PURCHASING.PAY @ organization | **required** | — |
| GET | `/api/v1/supplier-payments?organizationId*&supplierId&from&to&cursor&limit` | `getSupplierPayments` | 200 | `CursorPageSupplierPaymentResponse` | PURCHASING.READ (filters) @ organization | — | — |
| GET | `/api/v1/supplier-payments/{id}` | `getSupplierPaymentsById` | 200 | `SupplierPaymentResponse` | PURCHASING.READ (filters) @ organization | — | — |
| GET | `/api/v1/suppliers/{supplierId}/statement?organizationId*&from&to` | `getSuppliersBySupplierIdStatement` | 200 | `array of SupplierStatementLineResponse` | PURCHASING.READ @ organization | — | — |

### sales — order → delivery → invoice → receipt, quick sale, templates, prices (31)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| POST | `/api/v1/customer-prices` | `postCustomerPrices` | 201 | `CustomerPriceResponse` | SALES.MANAGE_PRICES @ organization | **required** | — |
| GET | `/api/v1/customer-prices?organizationId*&customerId*` | `getCustomerPrices` | 200 | `array of CustomerPriceResponse` | SALES.READ (filters) @ organization | — | — |
| GET | `/api/v1/sales-prices/suggest?organizationId*&customerId*&productId*&uomId*` | `getSalesPricesSuggest` | 200 | `PriceSuggestionResponse` | SALES.READ (filters) @ organization | — | — |
| POST | `/api/v1/customer-receipts` | `postCustomerReceipts` | 201 | `CustomerReceiptResponse` | SALES.RECEIVE | **required** | — |
| GET | `/api/v1/customer-receipts?organizationId*&locationId&orgUnitId&customerId&from&to&cursor&limit` | `getCustomerReceipts` | 200 | `CursorPageCustomerReceiptResponse` | signed in | — | — |
| GET | `/api/v1/customer-receipts/{id}` | `getCustomerReceiptsById` | 200 | `CustomerReceiptResponse` | SALES.READ (filters) | — | — |
| GET | `/api/v1/customers/{customerId}/statement?organizationId*&from&to` | `getCustomersByCustomerIdStatement` | 200 | `array of CustomerStatementLineResponse` | SALES.READ @ organization | — | — |
| POST | `/api/v1/deliveries` | `postDeliveries` | 201 | `DeliveryResponse` | SALES.SELL | **required** | — |
| POST | `/api/v1/deliveries/{id}/reverse` | `postDeliveriesByIdReverse` | 201 | `DeliveryResponse` | SALES.SELL | **required** | — |
| GET | `/api/v1/deliveries?organizationId*&locationId&orgUnitId&customerId&salesOrderId&from&to&invoiceStatus&cursor&limit` | `getDeliveries` | 200 | `CursorPageDeliveryResponse` | signed in | — | — |
| GET | `/api/v1/deliveries/{id}` | `getDeliveriesById` | 200 | `DeliveryResponse` | SALES.READ (filters) | — | — |
| POST | `/api/v1/sales-orders/quick-sale` | `postSalesOrdersQuickSale` | 201 | `QuickSaleResponse` | SALES.READ, SALES.RECEIVE, SALES.SELL | **required** | — |
| POST | `/api/v1/recurring-order-templates` | `postRecurringOrderTemplates` | 201 | `RecurringOrderTemplateResponse` | SALES.MANAGE_TEMPLATES | optional | — |
| PUT | `/api/v1/recurring-order-templates/{id}` | `putRecurringOrderTemplatesById` | 200 | `RecurringOrderTemplateResponse` | SALES.MANAGE_TEMPLATES | — | **required** |
| POST | `/api/v1/recurring-order-templates/{id}/pause` | `postRecurringOrderTemplatesByIdPause` | 200 | `RecurringOrderTemplateResponse` | SALES.MANAGE_TEMPLATES | — | — |
| POST | `/api/v1/recurring-order-templates/{id}/resume` | `postRecurringOrderTemplatesByIdResume` | 200 | `RecurringOrderTemplateResponse` | SALES.MANAGE_TEMPLATES | — | — |
| POST | `/api/v1/recurring-order-templates/{id}/archive` | `postRecurringOrderTemplatesByIdArchive` | 200 | `RecurringOrderTemplateResponse` | SALES.MANAGE_TEMPLATES | — | — |
| GET | `/api/v1/recurring-order-templates/due?organizationId*&date*` | `getRecurringOrderTemplatesDue` | 200 | `array of DueDeliveryResponse` | SALES.READ (filters) | — | — |
| POST | `/api/v1/recurring-order-templates/due/drafts` | `postRecurringOrderTemplatesDueDrafts` | 200 | `PreparedDraftsResponse` | SALES.SELL @ each template's warehouse (checked in `SalesOrderService.planDraft`) | **required** | — |
| GET | `/api/v1/recurring-order-templates/{id}` | `getRecurringOrderTemplatesById` | 200 | `RecurringOrderTemplateResponse` | SALES.READ (filters) | — | — |
| GET | `/api/v1/recurring-order-templates?organizationId*&customerId*&cursor&limit` | `getRecurringOrderTemplates` | 200 | `CursorPageRecurringOrderTemplateResponse` | SALES.READ (filters) | — | — |
| POST | `/api/v1/sales-invoices` | `postSalesInvoices` | 201 | `SalesInvoiceResponse` | SALES.READ, SALES.SELL | **required** | — |
| GET | `/api/v1/sales-invoices?organizationId*&locationId&orgUnitId&customerId&from&to&paymentStatus&cursor&limit` | `getSalesInvoices` | 200 | `CursorPageSalesInvoiceResponse` | signed in | — | — |
| GET | `/api/v1/sales-invoices/{id}` | `getSalesInvoicesById` | 200 | `SalesInvoiceResponse` | SALES.READ (filters) | — | — |
| POST | `/api/v1/sales-orders` | `postSalesOrders` | 201 | `SalesOrderResponse` | SALES.SELL | **required** | — |
| POST | `/api/v1/sales-orders/{id}/confirm` | `postSalesOrdersByIdConfirm` | 200 | `SalesOrderResponse` | SALES.SELL | **required** | — |
| PUT | `/api/v1/sales-orders/{id}/lines/{lineId}/price` | `putSalesOrdersByIdLinesByLineIdPrice` | 200 | `SalesOrderResponse` | SALES.SELL | **required** | — |
| POST | `/api/v1/sales-orders/{id}/cancel` | `postSalesOrdersByIdCancel` | 200 | `SalesOrderResponse` | SALES.MANAGE | **required** | — |
| POST | `/api/v1/sales-orders/{id}/close` | `postSalesOrdersByIdClose` | 200 | `SalesOrderResponse` | SALES.MANAGE | **required** | — |
| GET | `/api/v1/sales-orders/{id}` | `getSalesOrdersById` | 200 | `SalesOrderResponse` | SALES.READ (filters) | — | — |
| GET | `/api/v1/sales-orders?organizationId*&locationId&orgUnitId&status&cursor&limit` | `getSalesOrders` | 200 | `CursorPageSalesOrderResponse` | signed in | — | — |

### accounting — chart, fiscal calendar, journal, ledger reads (18)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/accounts?organizationId*&status&cursor&limit` | `getAccounts` | 200 | `CursorPageAccountView` | ACCOUNTING.READ (filters) @ organization | — | — |
| GET | `/api/v1/accounts/{id}` | `getAccountsById` | 200 | `AccountView` | ACCOUNTING.READ (filters) @ organization | — | — |
| POST | `/api/v1/accounts` | `postAccounts` | 201 | `AccountView` | ACCOUNTING.MANAGE_ACCOUNTS @ organization | optional | — |
| PUT | `/api/v1/accounts/{id}` | `putAccountsById` | 200 | `AccountView` | ACCOUNTING.MANAGE_ACCOUNTS @ organization | — | **required** |
| POST | `/api/v1/accounts/{id}/archive` | `postAccountsByIdArchive` | 200 | `AccountView` | ACCOUNTING.MANAGE_ACCOUNTS @ organization | — | — |
| POST | `/api/v1/accounts/{id}/activate` | `postAccountsByIdActivate` | 200 | `AccountView` | ACCOUNTING.MANAGE_ACCOUNTS @ organization | — | — |
| GET | `/api/v1/fiscal-years?organizationId*` | `getFiscalYears` | 200 | `array of FiscalYearView` | ACCOUNTING.READ (filters) @ organization | — | — |
| GET | `/api/v1/fiscal-years/{id}` | `getFiscalYearsById` | 200 | `FiscalYearView` | ACCOUNTING.READ (filters) @ organization | — | — |
| POST | `/api/v1/fiscal-years` | `postFiscalYears` | 201 | `FiscalYearView` | ACCOUNTING.MANAGE_ACCOUNTS @ organization | optional | — |
| POST | `/api/v1/fiscal-periods/{id}/close` | `postFiscalPeriodsByIdClose` | 200 | `FiscalPeriodView` | ACCOUNTING.CLOSE_PERIOD @ organization | — | — |
| POST | `/api/v1/fiscal-periods/{id}/reopen` | `postFiscalPeriodsByIdReopen` | 200 | `FiscalPeriodView` | ACCOUNTING.CLOSE_PERIOD @ organization | — | — |
| POST | `/api/v1/journal-entries` | `postJournalEntries` | 201 | `JournalEntryView` | ACCOUNTING.POST @ organization | **required** | — |
| GET | `/api/v1/journal-entries?organizationId*&locationId&orgUnitId&sourceDocType&accountId&from&to&cursor&limit` | `getJournalEntries` | 200 | `CursorPageJournalEntryView` | ACCOUNTING.READ (filters) @ organization | — | — |
| GET | `/api/v1/journal-entries/{id}` | `getJournalEntriesById` | 200 | `JournalEntryView` | ACCOUNTING.READ (filters) @ organization | — | — |
| POST | `/api/v1/journal-entries/{id}/reverse` | `postJournalEntriesByIdReverse` | 201 | `JournalEntryView` | ACCOUNTING.POST @ organization | **required** | — |
| GET | `/api/v1/ledger/trial-balance?organizationId*&fiscalYearId*&asOf` | `getLedgerTrialBalance` | 200 | `array of TrialBalanceRow` | ACCOUNTING.READ @ organization | — | — |
| GET | `/api/v1/ledger/accounts/{accountId}/balance?asOf` | `getLedgerAccountsByAccountIdBalance` | 200 | `AccountBalanceView` | ACCOUNTING.READ (filters) @ organization | — | — |
| GET | `/api/v1/ledger/entries?organizationId*&sourceDocType*&sourceDocId*` | `getLedgerEntries` | 200 | `array of JournalEntryView` | ACCOUNTING.READ @ organization | — | — |

### platform — audit log, signing keys (2)

| Method | Path (query, `*` required) | operationId | Status | Returns | Permission @ scope | Idempotency-Key | If-Match |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/audit-log?cursor&limit&actorId&entityType&entityId` | `getAuditLog` | 200 | `CursorPageAuditEntryView` | super admin | — | — |
| GET | `/.well-known/jwks.json` | `getWellKnownJwksJson` | 200 | `—` | public | — | — |
<!-- tables:end -->
