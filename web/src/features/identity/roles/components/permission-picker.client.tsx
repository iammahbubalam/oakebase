"use client"; // permission picker manages interactive selection across module groups

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { FormError } from "@/components/patterns/form-error";
import { MODULE_PERMISSIONS } from "../permissions";

export interface PermissionPickerProps {
  value: string[];
  onChange: (value: string[]) => void;
  error?: string;
  disabled?: boolean;
  /** The permissions this person may put in a role (guide R2/R4); `null` = all (a super admin). A permission already in the role stays shown. */
  grantable?: ReadonlySet<string> | null;
}

export function PermissionPicker({
  value,
  onChange,
  error,
  disabled = false,
  grantable = null,
}: PermissionPickerProps) {
  const selectedSet = new Set(value);

  const toggle = (code: string) => {
    if (disabled) return;
    if (selectedSet.has(code)) {
      onChange(value.filter((c) => c !== code));
    } else {
      onChange([...value, code]);
    }
  };

  const selectModule = (moduleCodes: string[]) => {
    if (disabled) return;
    const next = new Set(value);
    for (const code of moduleCodes) {
      next.add(code);
    }
    onChange(Array.from(next));
  };

  const deselectModule = (moduleCodes: string[]) => {
    if (disabled) return;
    const toRemove = new Set(moduleCodes);
    onChange(value.filter((c) => !toRemove.has(c)));
  };

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <label className="text-sm font-medium text-foreground">
            Permissions <span className="text-destructive">*</span>
          </label>
          <p className="text-xs text-muted-foreground">Select the capabilities granted by this role.</p>
        </div>
        <Badge variant="secondary">{value.length} selected</Badge>
      </div>

      {error && <FormError error={null} messages={[error]} />}

      <div className="space-y-6">
        {MODULE_PERMISSIONS.map((group) => ({
          ...group,
          permissions: group.permissions.filter(
            (p) => grantable === null || grantable.has(p.code) || selectedSet.has(p.code),
          ),
        }))
          .filter((group) => group.permissions.length > 0)
          .map((group) => {
            const groupCodes = group.permissions.map((p) => p.code);
            const selectedInGroup = groupCodes.filter((c) => selectedSet.has(c)).length;
            const allInGroupSelected = selectedInGroup === groupCodes.length;

            return (
              <fieldset key={group.module} className="rounded-lg border border-border p-4 shadow-xs">
                <legend className="flex items-center gap-2 px-2 text-sm font-semibold text-foreground">
                  <span>{group.label}</span>
                  <Badge variant="outline" className="text-xs">
                    {selectedInGroup} / {groupCodes.length}
                  </Badge>
                </legend>

                <div className="mb-3 flex justify-end gap-2">
                  <Button
                    type="button"
                    size="sm"
                    variant="ghost"
                    className="h-7 px-2 text-xs"
                    disabled={disabled || allInGroupSelected}
                    onClick={() => selectModule(groupCodes)}
                  >
                    Select all
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    variant="ghost"
                    className="h-7 px-2 text-xs"
                    disabled={disabled || selectedInGroup === 0}
                    onClick={() => deselectModule(groupCodes)}
                  >
                    Deselect all
                  </Button>
                </div>

                <div className="grid gap-3 sm:grid-cols-2">
                  {group.permissions.map((perm) => {
                    const checked = selectedSet.has(perm.code);
                    return (
                      <label
                        key={perm.code}
                        className={`flex cursor-pointer items-start gap-3 rounded-md border p-3 text-sm transition-colors ${
                          checked ? "border-primary/50 bg-primary/5" : "border-border hover:bg-muted/50"
                        } ${disabled ? "cursor-not-allowed opacity-60" : ""}`}
                      >
                        <Checkbox
                          checked={checked}
                          disabled={disabled}
                          onChange={() => toggle(perm.code)}
                          className="mt-0.5"
                        />
                        <div className="min-w-0 flex-1">
                          <div className="flex flex-wrap items-center justify-between gap-1">
                            <span className="font-medium text-foreground">{perm.action}</span>
                            <span className="font-mono text-xs text-muted-foreground">{perm.code}</span>
                          </div>
                          <p className="mt-0.5 text-xs text-muted-foreground">{perm.description}</p>
                        </div>
                      </label>
                    );
                  })}
                </div>
              </fieldset>
            );
          })}
      </div>
    </div>
  );
}
