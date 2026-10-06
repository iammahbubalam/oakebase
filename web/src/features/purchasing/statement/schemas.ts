import * as z from "zod/mini";

export const statementFiltersSchema = z.object({
  from: z.optional(z.string()),
  to: z.optional(z.string()),
});

export type StatementFilters = z.infer<typeof statementFiltersSchema>;
