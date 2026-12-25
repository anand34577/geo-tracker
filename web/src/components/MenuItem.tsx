import type { LucideIcon } from "lucide-react";
import { cn } from "./ui";

/** A row in a popover menu: an action, or a link (`href`) that opens outside the app or downloads a file. */
export function MenuItem({ icon: Icon, label, onClick, href, download, danger }: { icon: LucideIcon; label: string; onClick?: () => void; href?: string; download?: boolean; danger?: boolean }) {
  const className = cn("flex h-9 w-full items-center gap-2.5 rounded-lg px-2.5 text-left text-sm hover:bg-surface-2", danger && "text-danger");
  const content = (
    <>
      <Icon className="size-4 shrink-0" aria-hidden />
      <span className="truncate">{label}</span>
    </>
  );
  if (href) return <a role="menuitem" href={href} download={download || undefined} {...(!download && { target: "_blank", rel: "noreferrer" })} onClick={onClick} className={className}>{content}</a>;
  return <button type="button" role="menuitem" onClick={onClick} className={className}>{content}</button>;
}
