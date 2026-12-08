import type { Metadata } from "next";
import ConnectRepository from "../_components/connect-repository";
import DashboardPageHeader from "../_components/dashboard-page-header";

const title = "Repositories";

export const metadata: Metadata = { title };

export default function RepositoriesPage() {
  return (
    <DashboardPageHeader
      title={title}
      description="Choose a GitHub repository to preview its details."
      actions={<ConnectRepository />}
    />
  );
}
