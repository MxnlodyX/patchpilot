import type { ReactNode } from "react";

export default function DashboardPageHeader({ title, description, actions }: {
  title: string;
  description: string;
  actions?: ReactNode;
}) {
  return (
    <header className="pp-page-header">
      <div>
        <h1>{title}</h1>
        <p>{description}</p>
      </div>
      {actions}
    </header>
  );
}

export function DashboardPlaceholder({ title }: { title: string }) {
  return <DashboardPageHeader title={title} description="This section is under development." />;
}
