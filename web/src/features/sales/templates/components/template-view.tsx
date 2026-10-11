import { DetailField, DetailSection } from "@/components/patterns/detail-section";
import { StatusBadge } from "@/components/patterns/status-badge";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { TEMPLATE_STATUS, toSlotRows, type Template } from "../mappers";

/** One standing order: where it delivers from, its dates, and what is delivered when. */
export function TemplateView({ template }: { template: Template }) {
  const rows = toSlotRows(template);
  return (
    <div className="space-y-4">
      <DetailSection title="Standing order">
        <DetailField label="Status" value={<StatusBadge {...TEMPLATE_STATUS[template.status]} />} />
        <DetailField
          label="Delivers from"
          value={`${template.warehouseCode} · branch ${template.branchCode}`}
        />
        <DetailField label="First day" value={template.startsOn} />
        <DetailField label="Last day" value={template.endsOn ?? "No end"} />
        {template.memo && <DetailField label="Memo" value={template.memo} />}
      </DetailSection>
      <div className="overflow-x-auto rounded-lg border bg-card">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>When</TableHead>
              <TableHead>What is delivered</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.map((row, index) => (
              <TableRow key={index}>
                <TableCell>{row.when}</TableCell>
                <TableCell>{row.what}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
    </div>
  );
}
