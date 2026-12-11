import type { Metadata } from "next";
import DashboardPageHeader from "../_components/dashboard-page-header";
import RepositoryBrowser from "../_components/repository-browser";

export const metadata: Metadata = { title: "Repositories" };

export default function RepositoriesPage() {
  return (
    <>
      <DashboardPageHeader title="Repositories" description="Find a GitHub repository and select a branch to scan." />
      <RepositoryBrowser />
    </>
  );
}
