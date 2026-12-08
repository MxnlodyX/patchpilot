import type { DashboardIconName } from "./_components/dashboard-icon";

export const dashboardNavigation: {
  title: string;
  items: { label: string; icon: DashboardIconName; segment: string | null }[];
}[] = [
  {
    title: "Workspace",
    items: [
      { label: "Overview", icon: "overview", segment: null },
      { label: "Repositories", icon: "repository", segment: "repositories" },
    ],
  },
  {
    title: "Security",
    items: [
      { label: "Vulnerabilities", icon: "shield", segment: "vulnerabilities" },
      { label: "Remediation", icon: "wrench", segment: "remediation" },
      { label: "Pull Requests", icon: "pullRequest", segment: "pull-requests" },
    ],
  },
  {
    title: "Operations",
    items: [
      { label: "Scan History", icon: "history", segment: "scan-history" },
      { label: "Activity Logs", icon: "activity", segment: "activity-logs" },
    ],
  },
  {
    title: "Preferences",
    items: [{ label: "Settings", icon: "settings", segment: "settings" }],
  },
];

export const dashboardSections = dashboardNavigation.flatMap(({ items }) => items);
