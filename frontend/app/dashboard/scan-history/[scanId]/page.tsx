import type { Metadata } from "next";
import { ScanDetailsView } from "../../_components/scan-history";

export const metadata: Metadata = { title: "Scan details" };

export default function Page() {
  return <ScanDetailsView />;
}
