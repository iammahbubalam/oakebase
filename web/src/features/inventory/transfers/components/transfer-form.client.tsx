"use client"; // form state, product lines and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { PlusIcon, Trash2Icon } from "lucide-react";
import { useRouter } from "next/navigation";
import { useFieldArray, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { SearchPicker } from "@/components/patterns/search-picker.client";
import { productSearchKey, searchProducts, useProductRegistry } from "@/features/catalog";
import { PageHeader } from "@/components/patterns/page-header";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { orgPath } from "@/lib/url/org-path";
import { LocationOptions } from "@/components/patterns/location-options";
import type { StockLocation } from "../../locations/mappers";
import { useMoveStockNow, useOpenTransfer } from "../mutations";
import {
  OPEN_TRANSFER_FORM_FIELDS,
  TRANSFER_ERROR_FIELDS,
  openTransferFormDefaults,
  openTransferFormSchema,
  type OpenTransferFormValues,
} from "../schemas";

/**
 * Start a transfer between two places (any two locations). Three ways in:
 * **ask for stock** to come to a place (the other end sends what it has, then you confirm it arrived), **send
 * stock** out of a place (the other end confirms what arrived), or **move it now** between two places that are both the
 * person's own (one step: it leaves and arrives at once). Which ends are offered follows what this person may do: asking
 * needs the right at the receiving end, sending at the sending end, moving both.
 */
export function TransferForm({
  organizationId,
  orgSlug,
  timeZone,
  places,
  requestInto,
  sendFrom,
  receiveAt,
  defaults,
}: {
  organizationId: string;
  orgSlug: string;
  timeZone: string | null;
  /** Every place stock can be asked from or sent to. */
  places: StockLocation[];
  /** The places this person may ask stock **into** (receiving end). Empty when they may only send. */
  requestInto: StockLocation[];
  /** The places this person may send stock **out of**. Empty when they may only ask. */
  sendFrom: StockLocation[];
  /** The places this person may confirm arrivals at (with `sendFrom`, what an instant move needs). */
  receiveAt: StockLocation[];
  defaults?: { mode?: "REQUEST" | "SEND" | "MOVE"; fromLocationId?: string; toLocationId?: string };
}) {
  const router = useRouter();
  const initialMode = defaults?.mode ?? (requestInto.length > 0 ? "REQUEST" : "SEND");
  const form = useForm<OpenTransferFormValues>({
    resolver: zodResolver(openTransferFormSchema),
    defaultValues: openTransferFormDefaults(timeZone, {
      ...defaults,
      mode: initialMode,
      toLocationId:
        defaults?.toLocationId ??
        (initialMode === "REQUEST" && requestInto.length === 1 ? requestInto[0]!.id : ""),
      fromLocationId:
        defaults?.fromLocationId ?? (initialMode === "SEND" && sendFrom.length === 1 ? sendFrom[0]!.id : ""),
    }),
  });
  const { fields, append, remove } = useFieldArray({ control: form.control, name: "lines" });
  const mode = useWatch({ control: form.control, name: "mode" });
  const from = useWatch({ control: form.control, name: "fromLocationId" });
  const to = useWatch({ control: form.control, name: "toLocationId" });
  const registry = useProductRegistry();
  const lineValues = useWatch({ control: form.control, name: "lines" });
  const open = useOpenTransfer(organizationId, timeZone);
  const move = useMoveStockNow(organizationId, timeZone);
  const { onSubmit, formError, messages } = useSubmitForm({
    stampNow: { fields: ["occurredAt"], timeZone },
    form,
    submit: async (values) => {
      if (values.mode !== "MOVE") return open.mutateAsync(values);
      const done = await move.mutateAsync(values);
      return { id: done.transferId, transferNo: done.transferNo, status: "RECEIVED" as const };
    },
    fields: OPEN_TRANSFER_FORM_FIELDS,
    errorFields: TRANSFER_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(
        saved.status === "REQUESTED"
          ? `${saved.transferNo} requested`
          : saved.status === "RECEIVED"
            ? `${saved.transferNo} moved`
            : `${saved.transferNo} sent`,
      );
      router.push(orgPath(orgSlug, `/inventory/transfers/${saved.id}`));
    },
  });
  const { errors } = form.formState;
  const asking = mode === "REQUEST";
  const moving = mode === "MOVE";
  // Asking: the receiving end is one of mine, the sending end any other place. Sending: the reverse. Moving: both are mine.
  const fromChoices = asking
    ? places.filter((p) => p.id !== to)
    : sendFrom.filter((p) => !moving || p.id !== to);
  const toChoices = asking
    ? requestInto
    : moving
      ? receiveAt.filter((p) => p.id !== from)
      : places.filter((p) => p.id !== from);
  const canAsk = requestInto.length > 0;
  const canSend = sendFrom.length > 0;
  const canMove = sendFrom.length > 0 && receiveAt.length > 0;

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <PageHeader
        title="New stock transfer"
        description={
          asking
            ? "Ask for stock to be sent to a location. The place that holds it sends what it can."
            : moving
              ? "Move one product between two places you run, in one step."
              : "Send stock out of a location. The place that receives confirms what arrived."
        }
      />
      <form onSubmit={onSubmit} noValidate className="space-y-6">
        <FormError error={formError} messages={messages} />

        <fieldset className="rounded-lg border bg-card p-4">
          <legend className="px-1 text-sm font-medium">What do you want to do?</legend>
          <div className="flex flex-wrap gap-6">
            <label className="flex items-center gap-2 text-sm">
              <input
                type="radio"
                value="REQUEST"
                disabled={!canAsk}
                {...form.register("mode", { onChange: () => form.setValue("fromLocationId", "") })}
                className="size-4 accent-primary"
              />
              Ask for stock to come here
            </label>
            <label className="flex items-center gap-2 text-sm">
              <input
                type="radio"
                value="SEND"
                disabled={!canSend}
                {...form.register("mode", { onChange: () => form.setValue("toLocationId", "") })}
                className="size-4 accent-primary"
              />
              Send stock out of here
            </label>
            <label className="flex items-center gap-2 text-sm">
              <input
                type="radio"
                value="MOVE"
                disabled={!canMove}
                {...form.register("mode", { onChange: () => form.setValue("toLocationId", "") })}
                className="size-4 accent-primary"
              />
              Move it now (both places are mine)
            </label>
          </div>
        </fieldset>

        <div className="grid gap-4 rounded-lg border bg-card p-6 shadow-xs sm:grid-cols-2">
          <FormField
            label={asking ? "Ask for it from" : moving ? "Move it from" : "Send it from"}
            required
            error={errors.fromLocationId?.message}
          >
            {(field) => (
              <Select {...field} {...form.register("fromLocationId")}>
                <option value="">Choose a place…</option>
                <LocationOptions choices={fromChoices} />
              </Select>
            )}
          </FormField>
          <FormField
            label={asking ? "It comes to" : moving ? "Move it to" : "Send it to"}
            required
            error={errors.toLocationId?.message}
          >
            {(field) => (
              <Select {...field} {...form.register("toLocationId")}>
                <option value="">Choose a place…</option>
                <LocationOptions choices={toChoices} />
              </Select>
            )}
          </FormField>
          <FormField label="Date and time" required error={errors.occurredAt?.message}>
            {(field) => <Input {...field} type="datetime-local" {...form.register("occurredAt")} />}
          </FormField>
          <FormField
            label="Memo"
            description="Optional — a vehicle, a driver, a reason."
            error={errors.memo?.message}
          >
            {(field) => <Textarea {...field} rows={1} {...form.register("memo")} />}
          </FormField>
        </div>

        <section aria-labelledby="transfer-lines" className="rounded-lg border bg-card p-4">
          <h2 id="transfer-lines" className="mb-3 text-base font-semibold">
            Products
          </h2>
          <ul className="grid gap-3">
            {fields.map((field, index) => (
              <li key={field.id}>
                <fieldset className="grid gap-3 rounded-md border p-3 md:grid-cols-[minmax(0,3fr)_8rem_auto] md:items-start">
                  <legend className="sr-only">Product {index + 1}</legend>
                  <FormField
                    label="Product"
                    labelClassName="md:sr-only"
                    required
                    error={errors.lines?.[index]?.productId?.message}
                  >
                    {(f) => (
                      <SearchPicker
                        {...f}
                        queryKey={productSearchKey(organizationId, true)}
                        search={searchProducts(organizationId, { activeOnly: true })}
                        selected={registry.get(lineValues?.[index]?.productId ?? "")}
                        value={lineValues?.[index]?.productId ?? ""}
                        placeholder="Type a code or name"
                        onChange={(id, product) => {
                          registry.remember(product);
                          form.setValue(`lines.${index}.productId`, id, { shouldDirty: true });
                        }}
                      />
                    )}
                  </FormField>
                  <FormField
                    label="Quantity"
                    labelClassName="md:sr-only"
                    required
                    error={errors.lines?.[index]?.quantity?.message}
                  >
                    {(f) => (
                      <Input
                        {...f}
                        inputMode="decimal"
                        className="text-right"
                        {...form.register(`lines.${index}.quantity`)}
                      />
                    )}
                  </FormField>
                  <Button
                    type="button"
                    variant="ghost"
                    size="icon-sm"
                    aria-label={`Remove product ${index + 1}`}
                    disabled={fields.length === 1}
                    onClick={() => remove(index)}
                  >
                    <Trash2Icon />
                  </Button>
                </fieldset>
              </li>
            ))}
          </ul>
          {(errors.lines?.message ?? errors.lines?.root?.message) && (
            <p role="alert" className="mt-2 text-xs text-destructive">
              {errors.lines?.message ?? errors.lines?.root?.message}
            </p>
          )}
          <Button
            type="button"
            variant="outline"
            size="sm"
            className="mt-3"
            hidden={moving}
            onClick={() => append({ productId: "", quantity: "" })}
          >
            <PlusIcon data-icon="inline-start" />
            Add product
          </Button>
        </section>

        <FormActions
          align="start"
          submitLabel={asking ? "Request stock" : moving ? "Move stock" : "Send stock"}
          pending={open.isPending || move.isPending}
          cancelHref={orgPath(orgSlug, "/inventory/transfers")}
        />
      </form>
    </div>
  );
}
