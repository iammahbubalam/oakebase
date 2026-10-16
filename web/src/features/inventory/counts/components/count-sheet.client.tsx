"use client"; // the sheet: typed quantities, live differences, save, post, cancel

import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import { PlusIcon, Trash2Icon } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useFieldArray, useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/patterns/confirm-dialog.client";
import { FormError } from "@/components/patterns/form-error";
import { OptionPicker, type PickerOption } from "@/components/patterns/option-picker.client";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { isApiError } from "@/data/api/errors";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import { compareDecimals, QUANTITY_SCALE, subtractDecimals } from "@/domain/decimal";
import { formatQuantity } from "@/domain/quantity";
import { batchesKeys } from "../../batches/keys";
import { fetchBatchesPage } from "../../batches/queries";
import { COUNT_REASONS, previewVariance, type StockCount } from "../mappers";
import { useEndCount, useSaveSheet } from "../mutations";
import {
  COUNT_SHEET_ERROR_FIELDS,
  COUNT_SHEET_FIELDS,
  countSheetDefaults,
  countSheetSchema,
  countedRows,
  emptySheetLine,
  type CountSheetValues,
} from "../schemas";

export type CountProduct = { id: string; code: string; name: string; batchTracked: boolean };

/**
 * The sheet of an open count. A blank row is *not counted* (it stays out of the posting) and `0` means "none found" — the two are
 * never mixed up. The person types what is on the shelf; the difference is shown as counted minus what the books held at the count
 * time and is never typed. A person who may not adjust stock gets a **blind** sheet: no "should be" column, no difference, no value.
 * Unit costs are asked only once the server says a line needs one (more found than the books hold, and no average cost yet).
 */
export function CountSheet({
  organizationId,
  count,
  products,
  batchLabels,
  canPost,
  canCancel,
}: {
  organizationId: string;
  count: StockCount;
  /** Active products, for adding a row. */
  products: readonly CountProduct[];
  /** Names for the batches already on the sheet, by id. */
  batchLabels: ReadonlyMap<string, string>;
  canPost: boolean;
  canCancel: boolean;
}) {
  const router = useRouter();
  const visible = count.bookQuantityVisible;
  const form = useForm<CountSheetValues>({
    resolver: zodResolver(countSheetSchema),
    defaultValues: countSheetDefaults(count, batchLabels),
  });
  const { fields, append, remove } = useFieldArray({ control: form.control, name: "lines" });
  const lines = useWatch({ control: form.control, name: "lines" });
  const [needCosts, setNeedCosts] = useState(count.lines.some((line) => line.unitCost !== null));
  const save = useSaveSheet(organizationId, count);
  const end = useEndCount(organizationId, count.id);
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: async (values) => {
      try {
        return await save.mutateAsync(values);
      } catch (error) {
        if (isApiError(error) && error.code === "INVENTORY.COUNT_UNIT_COST_REQUIRED") setNeedCosts(true);
        throw error;
      }
    },
    fields: COUNT_SHEET_FIELDS,
    errorFields: COUNT_SHEET_ERROR_FIELDS,
    onSuccess: () => toast.success("Sheet saved"),
  });
  const { errors, isDirty } = form.formState;
  const sheetError = errors.lines?.message ?? errors.lines?.root?.message;
  const nothingCountedYet = count.lines.every((line) => line.countedQuantity === null);
  const typedCount = countedRows(form.getValues());

  /** Post, and if the server asks for a unit cost, show the cost column before reporting the refusal. */
  async function post() {
    try {
      await end.mutateAsync("post");
      toast.success(`${count.countNo} posted`);
    } catch (error) {
      if (isApiError(error) && error.code === "INVENTORY.COUNT_UNIT_COST_REQUIRED") setNeedCosts(true);
      throw error;
    }
  }

  return (
    <form onSubmit={onSubmit} noValidate className="mt-6 space-y-4">
      {!visible && (
        <p role="status" className="rounded-lg border border-dashed p-3 text-sm text-muted-foreground">
          <strong className="text-foreground">Blind count.</strong> Count what is on the shelf and type it in.
          What the books expect is not shown to you, so the count is honest; someone who may adjust stock
          posts it.
        </p>
      )}
      {stale && (
        <StaleBanner what="this count" actionLabel="Show the latest" onAction={() => router.refresh()} />
      )}
      <FormError error={formError} messages={messages} />

      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Product</TableHead>
              {visible && <TableHead className="text-right">Books say</TableHead>}
              <TableHead className="w-40 text-right">Counted</TableHead>
              {visible && <TableHead className="text-right">Difference</TableHead>}
              <TableHead className="w-44">If short</TableHead>
              {needCosts && <TableHead className="w-32 text-right">Unit cost</TableHead>}
              <TableHead className="w-10">
                <span className="sr-only">Remove</span>
              </TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {fields.length === 0 && (
              <TableRow>
                <TableCell colSpan={7} className="text-center text-sm text-muted-foreground">
                  Nothing on the sheet yet — add the products you are counting below.
                </TableCell>
              </TableRow>
            )}
            {fields.map((field, index) => {
              const row = lines?.[index];
              const counted = row?.countedQuantity ?? "";
              const expected = row && row.expected !== "" ? row.expected : null;
              const diff = previewVariance(expected, counted);
              const isShort = diff !== null && compareDecimals(diff, "0", QUANTITY_SCALE) < 0;
              const askReason = counted.trim() !== "" && (!visible || isShort);
              const rowErrors = errors.lines?.[index];
              return (
                <TableRow key={field.id}>
                  <TableCell>
                    <div className="font-medium">{row?.productName}</div>
                    <div className="font-mono text-xs text-muted-foreground">
                      {row?.productCode}
                      {row?.batchLabel ? ` · ${row.batchLabel}` : ""}
                    </div>
                    {rowErrors?.productId?.message && (
                      <p role="alert" className="text-xs text-destructive">
                        {rowErrors.productId.message}
                      </p>
                    )}
                  </TableCell>
                  {visible && (
                    <TableCell className="text-right tabular-nums">
                      {expected === null ? "—" : formatQuantity(expected)}
                    </TableCell>
                  )}
                  <TableCell className="text-right">
                    <Input
                      inputMode="decimal"
                      className="text-right"
                      aria-label={`Counted: ${row?.productName ?? ""}`}
                      placeholder="not counted"
                      aria-invalid={Boolean(rowErrors?.countedQuantity)}
                      {...form.register(`lines.${index}.countedQuantity`)}
                    />
                    {rowErrors?.countedQuantity?.message && (
                      <p role="alert" className="mt-1 text-xs text-destructive">
                        {rowErrors.countedQuantity.message}
                      </p>
                    )}
                  </TableCell>
                  {visible && (
                    <TableCell className="text-right tabular-nums">
                      {diff === null ? (
                        <span className="text-muted-foreground">
                          {counted.trim() === "" ? "not counted" : "—"}
                        </span>
                      ) : compareDecimals(diff, "0", QUANTITY_SCALE) === 0 ? (
                        "matches"
                      ) : isShort ? (
                        <span className="text-destructive">
                          {formatQuantity(subtractDecimals("0", diff, QUANTITY_SCALE))} short
                        </span>
                      ) : (
                        <span>+{formatQuantity(diff)} over</span>
                      )}
                    </TableCell>
                  )}
                  <TableCell>
                    {askReason ? (
                      <Select
                        aria-label={`Reason: ${row?.productName ?? ""}`}
                        {...form.register(`lines.${index}.reason`)}
                      >
                        <option value="">Recount (default)</option>
                        {COUNT_REASONS.filter((r) => r.value !== "RECOUNT").map((r) => (
                          <option key={r.value} value={r.value}>
                            {r.label}
                          </option>
                        ))}
                      </Select>
                    ) : (
                      <span className="text-muted-foreground">—</span>
                    )}
                  </TableCell>
                  {needCosts && (
                    <TableCell className="text-right">
                      <Input
                        inputMode="decimal"
                        className="text-right"
                        aria-label={`Unit cost: ${row?.productName ?? ""}`}
                        {...form.register(`lines.${index}.unitCost`)}
                      />
                      {rowErrors?.unitCost?.message && (
                        <p role="alert" className="mt-1 text-xs text-destructive">
                          {rowErrors.unitCost.message}
                        </p>
                      )}
                    </TableCell>
                  )}
                  <TableCell>
                    <Button
                      type="button"
                      variant="ghost"
                      size="icon-sm"
                      aria-label={`Remove ${row?.productName ?? "line"}`}
                      onClick={() => remove(index)}
                    >
                      <Trash2Icon />
                    </Button>
                  </TableCell>
                </TableRow>
              );
            })}
          </TableBody>
        </Table>
      </div>
      {sheetError && (
        <p role="alert" className="text-sm text-destructive">
          {sheetError}
        </p>
      )}

      <AddProduct
        organizationId={organizationId}
        products={products}
        onAdd={(line) => append(line, { shouldFocus: false })}
      />

      <div className="flex flex-wrap items-center gap-2 border-t pt-4">
        <Button type="submit" disabled={save.isPending || !isDirty} aria-busy={save.isPending}>
          Save sheet
        </Button>
        {canPost && (
          <ConfirmDialog
            title={`Post ${count.countNo}?`}
            confirmLabel="Post count"
            trigger={
              <Button type="button" variant="outline" disabled={isDirty || nothingCountedYet}>
                Post count
              </Button>
            }
            onConfirm={post}
          >
            <p>
              The books are corrected to what was counted: stock adjustments are recorded and one journal
              entry is posted. A posted count cannot be changed — a mistake is corrected with a new
              adjustment. Rows left blank are not touched.
            </p>
          </ConfirmDialog>
        )}
        {canCancel && (
          <ConfirmDialog
            title={`Cancel ${count.countNo}?`}
            confirmLabel="Cancel count"
            destructive
            trigger={
              <Button type="button" variant="outline" className="text-destructive hover:text-destructive">
                Cancel count
              </Button>
            }
            onConfirm={async () => {
              await end.mutateAsync("cancel");
              toast.success(`${count.countNo} cancelled`);
            }}
          >
            <p>The count ends and nothing is posted. You can open a new one.</p>
          </ConfirmDialog>
        )}
        <span className="text-xs text-muted-foreground" role="status">
          {isDirty
            ? "Unsaved changes — save the sheet before posting."
            : nothingCountedYet
              ? "Count at least one product before posting."
              : `${typedCount} counted`}
        </span>
      </div>
    </form>
  );
}

/** Add a product (and, for a batch-tracked one, the batch) to the sheet. The books' figure for it appears once the sheet is saved. */
function AddProduct({
  organizationId,
  products,
  onAdd,
}: {
  organizationId: string;
  products: readonly CountProduct[];
  onAdd: (line: ReturnType<typeof emptySheetLine>) => void;
}) {
  const [productId, setProductId] = useState("");
  const [batchId, setBatchId] = useState("");
  const product = products.find((p) => p.id === productId);
  const options: PickerOption[] = products.map((p) => ({
    id: p.id,
    label: `${p.code} — ${p.name}`,
    keys: [p.code],
  }));
  const batches = useQuery({
    queryKey: batchesKeys.options(organizationId, productId),
    queryFn: () => fetchBatchesPage(productId, false)(undefined, 100),
    enabled: Boolean(product?.batchTracked),
  });
  const batch = batches.data?.items.find((b) => b.id === batchId);
  const ready = Boolean(product) && (!product?.batchTracked || Boolean(batch));

  return (
    <div className="grid gap-3 rounded-lg border bg-card p-4 sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_auto] sm:items-end">
      <div className="grid gap-1.5">
        <span className="text-sm font-medium" id="count-add-label">
          Add a product
        </span>
        <OptionPicker
          aria-labelledby="count-add-label"
          options={options}
          value={productId}
          onChange={(id) => {
            setProductId(id);
            setBatchId("");
          }}
          placeholder="Type a code or name"
        />
      </div>
      {product?.batchTracked ? (
        <div className="grid gap-1.5">
          <label className="text-sm font-medium" htmlFor="count-add-batch">
            Batch
          </label>
          <Select id="count-add-batch" value={batchId} onChange={(e) => setBatchId(e.target.value)}>
            <option value="">Choose a batch…</option>
            {(batches.data?.items ?? []).map((b) => (
              <option key={b.id} value={b.id}>
                {b.batchNo}
                {b.expiresOn ? ` (expires ${b.expiresOn})` : ""}
              </option>
            ))}
          </Select>
        </div>
      ) : (
        <div />
      )}
      <Button
        type="button"
        variant="outline"
        disabled={!ready}
        onClick={() => {
          if (!product) return;
          onAdd(emptySheetLine(product, batch ? { id: batch.id, label: batch.batchNo } : undefined));
          setProductId("");
          setBatchId("");
        }}
      >
        <PlusIcon data-icon="inline-start" />
        Add to sheet
      </Button>
    </div>
  );
}
