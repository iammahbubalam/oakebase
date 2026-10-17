// Public, browser-safe surface of the catalog area (folder-structure.md).
export { ProductsPage } from "./products/components/products-page";
export { ProductDetail } from "./products/components/product-detail";
export { ProductConversions } from "./products/components/product-conversions";
export { ProductPrice } from "./products/components/product-price";
export { ProductForm } from "./products/components/product-form.client";
export { ProductStatusButton } from "./products/components/product-status-button.client";
export { productFormDefaults } from "./products/schemas";
export { CatalogSetupPage } from "./setup/components/catalog-setup-page";
export { CategoriesPage } from "./categories/components/categories-page";
export { UnitsPage } from "./units/components/units-page";
export { TaxCodesPage } from "./tax-codes/components/tax-codes-page";
export { ProductUnitSelect } from "./products/components/product-unit-select.client";
export { unitChoices, type Unit, type UnitChoice } from "./products/unit-choices";
export { productSearchKey, searchProducts, toProductPick, type ProductPick } from "./products/pick";
export { useProductRegistry, type ProductRegistry } from "./products/use-product-registry";
export { ProductName } from "./products/components/product-name.client";
