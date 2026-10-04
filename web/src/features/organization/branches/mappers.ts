import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

export type BranchView = components["schemas"]["BranchView"];
type Address = components["schemas"]["Address"];

export type BranchRow = {
  id: string;
  code: string;
  name: string;
  phone: string | null;
  email: string | null;
  address: Address;
  /** One line for the table: "Mirpur Road, Dhaka". */
  place: string | null;
  status: LifecycleStatus;
  version: number;
};

export function formatAddress(address: Address | null | undefined): string | null {
  if (!address) return null;
  const parts = [address.line1, address.line2, address.city, address.district, address.postalCode].filter(
    (p): p is string => Boolean(p && p.trim()),
  );
  return parts.length ? parts.join(", ") : null;
}

export function toBranchRow(view: BranchView): BranchRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    phone: view.phone,
    email: view.email,
    address: view.address ?? {},
    place: formatAddress(view.address),
    status: view.status,
    version: view.version,
  };
}
