"use client"; // a small search that navigates

import { PhoneIcon } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { isApiError } from "@/data/api/errors";
import { describe } from "@/lib/errors/describe";
import { orgPath } from "@/lib/url/org-path";
import { normalizePhone } from "../phone";
import { lookupCustomerByPhone } from "../queries";

/**
 * The counter's phone lookup: type the number however it is written (`01711-000 000`), open the
 * customer. The backend normalises the same way, so spacing never hides a customer.
 */
export function PhoneLookup({ organizationId, orgSlug }: { organizationId: string; orgSlug: string }) {
  const router = useRouter();
  const [value, setValue] = useState("");
  const [message, setMessage] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  async function find(event: React.FormEvent) {
    event.preventDefault();
    setMessage(null);
    const phone = normalizePhone(value);
    if (!phone) return setMessage("Enter 6 to 15 digits.");
    setPending(true);
    try {
      const customer = await lookupCustomerByPhone(organizationId, phone);
      router.push(orgPath(orgSlug, `/customers/${customer.id}`));
    } catch (error) {
      setMessage(
        isApiError(error) && error.category === "not_found"
          ? `No customer with ${phone}.`
          : describe(error).title,
      );
    } finally {
      setPending(false);
    }
  }

  return (
    <form
      onSubmit={find}
      className="flex items-start gap-2"
      role="search"
      aria-label="Find a customer by phone"
    >
      <div>
        <div className="relative">
          <PhoneIcon className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
          <Input
            type="tel"
            aria-label="Phone number"
            placeholder="Find by phone"
            className="w-48 pl-8"
            value={value}
            onChange={(e) => setValue(e.target.value)}
            aria-describedby={message ? "phone-lookup-message" : undefined}
          />
        </div>
        {message && (
          <p id="phone-lookup-message" role="status" className="mt-1 text-xs text-muted-foreground">
            {message}
          </p>
        )}
      </div>
      <Button type="submit" variant="outline" disabled={pending} aria-busy={pending}>
        Find
      </Button>
    </form>
  );
}
