import type { Metadata } from "next";
import { DashboardPlaceholder } from "../_components/dashboard-page-header";

const title = "Remediation";

export const metadata: Metadata = { title };

export default function Page() {
  return <DashboardPlaceholder title={title} />;
}
