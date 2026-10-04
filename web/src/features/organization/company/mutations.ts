import { api, unwrap } from "@/data/api/browser";
import { orNone } from "@/data/forms/fields";
import { ifMatch, useApiMutation } from "@/data/query/mutation";
import { companyKeys } from "./keys";
import type { CompanyFormValues } from "./schemas";

/** Save the company details — the whole record (a PUT), with `If-Match` for the version shown. */
export function useUpdateCompany(company: { id: string; version: number }) {
  return useApiMutation({
    call: (values: CompanyFormValues) =>
      unwrap(
        api.PUT("/api/v1/organizations/{id}", {
          params: { path: { id: company.id }, header: { "If-Match": ifMatch(company.version) } },
          body: {
            name: values.name.trim(),
            legalName: orNone(values.legalName),
            bin: orNone(values.bin),
            fiscalYearStartMonth: Number(values.fiscalYearStartMonth),
            timezone: values.timezone,
          },
        }),
      ),
    invalidates: () => [companyKeys.all(company.id)],
    // The organization's name is in the shell (switcher) and the timezone drives every date.
    refresh: true,
  });
}
