"use client"; // form state, validation and submit

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { CheckboxField } from "@/components/patterns/checkbox-field";
import { CodeInput, FixedCode } from "@/components/patterns/code-input";
import { FormActions } from "@/components/patterns/form-actions";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { StaleBanner } from "@/components/patterns/stale-banner";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { useSubmitForm } from "@/data/forms/use-submit-form";
import {
  ACCOUNT_ROLES,
  ACCOUNT_TYPES,
  defaultNormalBalance,
  type AccountRole,
  type AccountRow,
  type AccountType,
} from "../mappers";
import { useCreateAccount, useUpdateAccount } from "../mutations";
import {
  ACCOUNT_ERROR_FIELDS,
  ACCOUNT_FORM_FIELDS,
  accountFormSchema,
  type AccountFormValues,
} from "../schemas";

/** Every account of the chart, for the parent and role choices. */
type ChartAccount = Pick<AccountRow, "id" | "code" | "name" | "role" | "depth">;

/**
 * Create an account or change one. Code, type and normal balance are fixed once saved (documents and statements
 * quote them). A role (which automated posting lands here) belongs to exactly one account, so a role another account
 * already holds is shown with that account and cannot be chosen. Lives in a FormDialog.
 */
export function AccountForm({
  organizationId,
  chart,
  account,
  onDone,
}: {
  organizationId: string;
  chart: readonly ChartAccount[];
  account?: AccountRow;
  onDone: () => void;
}) {
  const router = useRouter();
  const form = useForm<AccountFormValues>({
    resolver: zodResolver(accountFormSchema(Boolean(account))),
    defaultValues: {
      code: account?.code ?? "",
      name: account?.name ?? "",
      accountType: account?.accountType ?? "ASSET",
      normalBalance: account?.normalBalance ?? "DEBIT",
      parentId: account?.parentId ?? "",
      postable: account?.postable ?? true,
      role: account?.role ?? "",
    },
  });
  const create = useCreateAccount(organizationId);
  const update = useUpdateAccount(organizationId, account ?? { id: "", version: 0 });
  const mutation = account ? update : create;
  const { onSubmit, formError, messages, stale } = useSubmitForm({
    form,
    submit: (values) => mutation.mutateAsync(values),
    fields: ACCOUNT_FORM_FIELDS,
    errorFields: ACCOUNT_ERROR_FIELDS,
    onSuccess: (saved) => {
      toast.success(account ? `${saved.code} saved` : `${saved.code} created`);
      onDone();
    },
  });
  const { errors } = form.formState;
  const postable = useWatch({ control: form.control, name: "postable" });
  const taken = new Map(
    chart.filter((a) => a.role && a.id !== account?.id).map((a) => [a.role as AccountRole, a.code]),
  );

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4">
      {stale && (
        <StaleBanner
          what="this account"
          actionLabel="Close and show the latest"
          onAction={() => {
            router.refresh();
            onDone();
          }}
        />
      )}
      <FormError error={formError} messages={messages} />
      <div className="grid gap-4 sm:grid-cols-[10rem_1fr]">
        {account ? (
          <FixedCode code={account.code} />
        ) : (
          <FormField label="Code" required error={errors.code?.message}>
            {(field) => <CodeInput {...field} autoFocus {...form.register("code")} />}
          </FormField>
        )}
        <FormField label="Name" required error={errors.name?.message}>
          {(field) => <Input {...field} autoFocus={Boolean(account)} {...form.register("name")} />}
        </FormField>
      </div>

      {account ? (
        <p className="text-sm text-muted-foreground">
          {ACCOUNT_TYPES[account.accountType]} · normal balance {account.normalBalance.toLowerCase()}. These
          cannot be changed once an account exists.
        </p>
      ) : (
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField label="Type" required error={errors.accountType?.message}>
            {(field) => (
              <Select
                {...field}
                {...form.register("accountType", {
                  // The usual side for the type; the user can still choose the other.
                  onChange: (e) =>
                    form.setValue("normalBalance", defaultNormalBalance(e.target.value as AccountType)),
                })}
              >
                {Object.entries(ACCOUNT_TYPES).map(([value, label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
              </Select>
            )}
          </FormField>
          <FormField
            label="Normal balance"
            required
            description="Which side increases it."
            error={errors.normalBalance?.message}
          >
            {(field) => (
              <Select {...field} {...form.register("normalBalance")}>
                <option value="DEBIT">Debit</option>
                <option value="CREDIT">Credit</option>
              </Select>
            )}
          </FormField>
        </div>
      )}

      <FormField
        label="Under"
        description="Optional. A heading this account belongs to."
        error={errors.parentId?.message}
      >
        {(field) => (
          <Select {...field} {...form.register("parentId")}>
            <option value="">No parent (top level)</option>
            {chart
              .filter((a) => a.id !== account?.id)
              .map((a) => (
                <option key={a.id} value={a.id}>
                  {"  ".repeat(a.depth)}
                  {a.code} — {a.name}
                </option>
              ))}
          </Select>
        )}
      </FormField>

      <CheckboxField
        label="Postable"
        hint="Journal entries can post to it. Leave off for a heading that only groups other accounts."
        {...form.register("postable")}
      />
      {!postable && account?.role && (
        <p
          role="status"
          className="rounded-lg bg-status-warning px-3 py-2 text-xs text-status-warning-foreground"
        >
          This account has a role, so automatic postings land here. A heading cannot receive them.
        </p>
      )}

      <FormField
        label="Role"
        description="Which automated posting lands here (receivables, stock, sales…). Optional."
        error={errors.role?.message}
      >
        {(field) => (
          <Select {...field} {...form.register("role")}>
            <option value="">No role</option>
            {Object.entries(ACCOUNT_ROLES).map(([value, label]) => {
              const holder = taken.get(value as AccountRole);
              return (
                <option key={value} value={value} disabled={Boolean(holder)}>
                  {label}
                  {holder ? ` — used by ${holder}` : ""}
                </option>
              );
            })}
          </Select>
        )}
      </FormField>

      <FormActions
        submitLabel={account ? "Save" : "Create account"}
        pending={mutation.isPending}
        onCancel={onDone}
      />
    </form>
  );
}
