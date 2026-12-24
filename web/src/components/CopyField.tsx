import { useState } from "react";
import { Check, Copy } from "lucide-react";
import { useTranslation } from "react-i18next";
import { copyText } from "../lib/clipboard";
import { Button, Field, Input } from "./ui";

/** A read-only value with a copy button. */
export function CopyField({ label, value }: { label: string; value: string }) {
  const { t } = useTranslation();
  const [copied, setCopied] = useState(false);
  return (
    <Field label={label}>
      {(id) => (
        <div className="flex gap-2">
          {value.includes("\n") ? (
            <textarea id={id} readOnly value={value} rows={value.split("\n").length} className="w-full rounded-lg border border-border-strong bg-surface-2 p-3 font-mono text-xs whitespace-pre" onFocus={(e) => e.target.select()} />
          ) : (
            <Input id={id} readOnly value={value} className="font-mono text-xs" onFocus={(e) => e.target.select()} />
          )}
          <Button size="icon" aria-label={t("common.copy")} onClick={() => copyText(value).then((ok) => { setCopied(ok); setTimeout(() => setCopied(false), 1500); })}>
            {copied ? <Check className="size-4 text-success" /> : <Copy className="size-4" />}
          </Button>
        </div>
      )}
    </Field>
  );
}
