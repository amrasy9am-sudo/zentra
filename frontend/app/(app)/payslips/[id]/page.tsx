"use client";

import { useParams } from "next/navigation";
import { PayslipDetail, PayslipView } from "@/components/PayslipView";
import { Button, ErrorNote, Loading, PageHeader } from "@/components/ui";
import { useApi, useSession } from "@/lib/api";
import { periodLabel } from "@/lib/format";

export default function PayslipPage() {
  const { id } = useParams<{ id: string }>();
  const s = useSession();
  const { data, error, reload } = useApi<PayslipDetail>(`/payslips/${id}`);
  if (error) return <ErrorNote msg={error} retry={reload} />;
  if (!data) return <Loading label="Loading the payslip" />;
  const back = s?.role === "HR_ADMIN" && data.payslip.employeeId !== s.employeeId ? { href: "/payroll", label: "Payroll" } : { href: "/me/payslips", label: "My payslips" };
  return (
    <>
      <PageHeader
        back={back}
        title={`${data.payslip.name.replace(/\s+(binti|bin|a\/p|a\/l)\s+.*/i, "")}, ${periodLabel(data.payslip.period)}`}
        actions={
          <Button variant="primary" href={`/api/payslips/${id}/pdf`}>
            Download PDF
          </Button>
        }
      />
      <PayslipView d={data} />
    </>
  );
}
