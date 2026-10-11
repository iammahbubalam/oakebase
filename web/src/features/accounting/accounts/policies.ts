import { can, type Session } from "@/domain/access";
import { Permission } from "@/generated/permissions";

const org = (organizationId: string) => ({ type: "ORGANIZATION", id: organizationId }) as const;

/** May see the books: accounts, journal, trial balance, fiscal calendar. */
export function canReadAccounting(session: Session, organizationId: string): boolean {
  return can(session, Permission.ACCOUNTING_READ, org(organizationId));
}

/** Create, change, archive accounts and create fiscal years: `ACCOUNTING.MANAGE_ACCOUNTS`. */
export function canManageAccounts(session: Session, organizationId: string): boolean {
  return can(session, Permission.ACCOUNTING_MANAGE_ACCOUNTS, org(organizationId));
}

/** Post and reverse manual journal entries: `ACCOUNTING.POST`. */
export function canPostJournal(session: Session, organizationId: string): boolean {
  return can(session, Permission.ACCOUNTING_POST, org(organizationId));
}

/** Close and reopen a fiscal period: `ACCOUNTING.CLOSE_PERIOD`. */
export function canClosePeriods(session: Session, organizationId: string): boolean {
  return can(session, Permission.ACCOUNTING_CLOSE_PERIOD, org(organizationId));
}
