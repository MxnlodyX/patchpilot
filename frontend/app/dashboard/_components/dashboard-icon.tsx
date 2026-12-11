const paths = {
  shield: "M12 22s7-3.5 7-9V5l-7-3-7 3v8c0 5.5 7 9 7 9Z",
  brand: "M12 22s7-3.5 7-9V5l-7-3-7 3v8c0 5.5 7 9 7 9ZM9 12l2 2 4-4",
  panel: "M4 4h16v16H4zM9 4v16m6-11-3 3 3 3",
  menu: "M4 6h16M4 12h16M4 18h16",
  overview: "M3 3h7v9H3zm11 0h7v5h-7zM3 16h7v5H3zm11-4h7v9h-7z",
  repository: "M4 3h5v5H4zm11 0h5v5h-5zM4 16h5v5H4zM6.5 8v8m0-3h7a4 4 0 0 0 4-4V8",
  wrench: "M14.6 6.4 18 3a5.5 5.5 0 0 0-7.1 6.9l-7 7a2.1 2.1 0 0 0 3 3l7-7a5.5 5.5 0 0 0 6.9-7.1L17.4 9Z",
  pullRequest: "M6 7v10m12 0v-6a4 4 0 0 0-4-4h-2m3-3-3 3 3 3M8 5a2 2 0 1 1-4 0 2 2 0 0 1 4 0Zm0 14a2 2 0 1 1-4 0 2 2 0 0 1 4 0Zm12 0a2 2 0 1 1-4 0 2 2 0 0 1 4 0Z",
  history: "M3 12a9 9 0 1 1 2.6 6.4M3 5v7h7m2-5v5l3 2",
  activity: "M2 12h5l3-8 4 16 3-8h5",
  settings: "M10 3h4l.7 2.4 2 .9 2.2-.9 2 3.5-1.7 1.7v2.8l1.7 1.7-2 3.5-2.2-.9-2 .9-.7 2.4h-4l-.7-2.4-2-.9-2.2.9-2-3.5 1.7-1.7v-2.8L3.1 8.9l2-3.5 2.2.9 2-.9L10 3Zm5 9a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z",
  chevron: "m9 6 6 6-6 6",
  signOut: "M10 17l5-5-5-5m5 5H3m9-8h7a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-7",
  search: "M16 16l4 4m-2-9a7 7 0 1 1-14 0 7 7 0 0 1 14 0Z",
  bell: "M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9Zm-8 12a2 2 0 0 0 4 0",
  help: "M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0Zm-12.5-3a2.5 2.5 0 1 1 4 2c-1 .7-1.5 1.1-1.5 2m0 4h.01",
  play: "m7 4 13 8-13 8V4Z",
  plus: "M12 5v14M5 12h14",
  close: "m6 6 12 12M18 6 6 18",
} as const;

export type DashboardIconName = keyof typeof paths;

export default function DashboardIcon({
  name,
  className = "size-4 shrink-0",
}: {
  name: DashboardIconName;
  className?: string;
}) {
  return (
    <svg
      aria-hidden="true"
      className={className}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.65"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d={paths[name]} />
    </svg>
  );
}
