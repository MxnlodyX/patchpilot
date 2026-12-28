import type { ReactNode } from "react";

export default function DashboardPageHeader({
  title,
  description,
  actions,
}: {
  title: string;
  description: string;
  actions?: ReactNode;
}) {
  return (
    <header className="flex flex-wrap items-start justify-between gap-x-6 gap-y-4">
      <div>
        <h1 className="text-3xl font-bold tracking-tight">{title}</h1>
        <p className="mt-2 text-sm text-zinc-400">{description}</p>
      </div>
      {actions}
    </header>
  );
}

export function DashboardPlaceholder({ title }: { title: string }) {
  return <DashboardPageHeader title={title} description="This section is under development." />;
}
