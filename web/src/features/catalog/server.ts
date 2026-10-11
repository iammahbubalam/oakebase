import "server-only";

// Public, server-only surface of the catalog area (folder-structure.md).
export {
  loadProductDetail,
  loadProductForEdit,
  loadProductFormOptions,
  loadProductsScreen,
} from "./products/loaders";
export {
  loadProductFilterOptions,
  loadProductOptions,
  loadUnitOptions,
  loadBaseUnitsOf,
  loadBaseUnitCodes,
  type BaseUnit,
  type ProductOption,
} from "./products/reference";
export { canManagePrice, canManageProducts, canReadPrice } from "./products/policies";
export { PRODUCT_FILTERS } from "./products/schemas";
export { catalogSetupLinks } from "./setup/links";
export { loadCategoriesScreen } from "./categories/loaders";
export { canManageCategories } from "./categories/policies";
export { loadUnitsScreen } from "./units/loaders";
export { canManageUnits } from "./units/policies";
export { loadTaxCodesScreen } from "./tax-codes/loaders";
export { canManageTaxCodes } from "./tax-codes/policies";
