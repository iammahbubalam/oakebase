import Link from "next/link";
import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { MoneyText } from "@/components/patterns/money-text";
import { StatusBadge } from "@/components/patterns/status-badge";
import { LIFECYCLE_STATUS } from "@/domain/lifecycle-status";
import { orgPath } from "@/lib/url/org-path";
import { ACCOUNT_ROLES, ACCOUNT_TYPES, type AccountView, type NaturalBalance } from "../mappers";

/** What an account is, and what it holds as of a day. The entries below it come from the journal, filtered to the account. */
export function AccountDetail({
  orgSlug,
  account,
  balance,
  asOfLabel,
  currency,
  parent,
}: {
  orgSlug: string;
  account: AccountView;
  balance: NaturalBalance;
  /** "now" or the chosen day, as people read it. */
  asOfLabel: string;
  currency: string | null;
  parent: { id: string; code: string; name: string } | null;
}) {
  return (
    <div className="space-y-6">
      <DetailSection title="Account">
        <DetailField label="Code" value={account.code} mono />
        <DetailField label="Name" value={account.name} />
        <DetailField label="Type" value={ACCOUNT_TYPES[account.accountType]} />
        <DetailField label="Normal side" value={account.normalBalance === "DEBIT" ? "Debit" : "Credit"} />
        <DetailField label="Role" value={account.role ? ACCOUNT_ROLES[account.role] : "—"} />
        <DetailField
          label="Part of"
          value={
            parent ? (
              <Link className="underline" href={orgPath(orgSlug, `/accounting/accounts/${parent.id}`)}>
                {parent.code} — {parent.name}
              </Link>
            ) : (
              "Top level"
            )
          }
        />
        <DetailField
          label="Kind"
          value={account.postable ? "Postable" : "Heading — nothing is posted to it directly"}
        />
        <DetailField label="Status" value={<StatusBadge {...LIFECYCLE_STATUS[account.status]} />} />
      </DetailSection>

      <DetailSection title={`Balance ${asOfLabel}`}>
        <DetailField
          label="Balance"
          value={
            balance.side === "NONE" ? (
              <MoneyText amount={balance.amount} currency={currency} />
            ) : (
              <span>
                <MoneyText amount={balance.amount} currency={currency} />{" "}
                <span className="text-sm text-muted-foreground">
                  {balance.side === "DEBIT" ? "Dr" : "Cr"}
                  {balance.unusual ? " — on the opposite side to this account's normal side" : ""}
                </span>
              </span>
            )
          }
        />
      </DetailSection>
    </div>
  );
}
