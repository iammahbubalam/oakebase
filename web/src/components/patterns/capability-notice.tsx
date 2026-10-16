/**
 * Says, in place of an action, that no place is set up for it ("No place can sell yet"). Shown when the person *may* do the thing
 * but every place they may do it at has the capability switched off — the fix is in Locations, not in their permissions
 * (guide §3.3). Never used for a missing permission: that is simply left out.
 */
export function CapabilityNotice({ what, fix }: { what: string; fix: string }) {
  return (
    <p role="status" className="rounded-lg border border-dashed p-4 text-sm text-muted-foreground">
      <strong className="text-foreground">{what}</strong> {fix}
    </p>
  );
}
