import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { ShieldCheck } from "lucide-react";
import { renderSVG } from "uqr";
import { useTranslation } from "react-i18next";
import { api, queryClient, useUser } from "../../lib/api";
import { CopyField } from "../../components/CopyField";
import { Button, Dialog, Field, Input, Notice, Section, useToast } from "../../components/ui";

type NewSecret = { secret: string; url: string };
const refreshMe = () => queryClient.invalidateQueries({ queryKey: ["me"] });

export function TwoFactorSection() {
  const { t } = useTranslation();
  const user = useUser();
  const [dialog, setDialog] = useState<"on" | "off" | null>(null);
  const close = () => setDialog(null);
  if (!user.has_password) return null; // single sign-on accounts get this from their provider
  return (
    <Section title={t("twoFactor.title")} description={t("twoFactor.desc")}>
      <div className="flex flex-wrap items-center gap-3">
        {user.two_factor && <p className="flex flex-1 items-center gap-2 text-sm font-medium"><ShieldCheck className="size-5 text-success" aria-hidden />{t("twoFactor.isOn")}</p>}
        {user.two_factor ? <Button onClick={() => setDialog("off")}>{t("twoFactor.turnOff")}</Button> : <Button variant="primary" onClick={() => setDialog("on")}>{t("twoFactor.setUp")}</Button>}
      </div>
      <Dialog open={dialog === "on"} onClose={close} title={t("twoFactor.setUp")}><Enable onDone={close} /></Dialog>
      <Dialog open={dialog === "off"} onClose={close} title={t("twoFactor.turnOff")}><Disable onDone={close} /></Dialog>
    </Section>
  );
}

function PasswordField({ value, onChange, error }: { value: string; onChange: (v: string) => void; error?: string }) {
  const { t } = useTranslation();
  return (
    <Field label={t("settings.currentPassword")} error={error}>
      {(id, d) => <Input id={id} aria-describedby={d} type="password" autoComplete="current-password" value={value} onChange={(e) => onChange(e.target.value)} />}
    </Field>
  );
}

function Enable({ onDone }: { onDone: () => void }) {
  const { t } = useTranslation();
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [key, setKey] = useState<NewSecret | null>(null);
  const start = useMutation({ mutationFn: () => api<NewSecret>("/me/2fa/new", { method: "POST" }), onSuccess: setKey });
  const enable = useMutation({
    meta: { inline: true }, // error shown in the form
    mutationFn: () => api<{ recovery_codes: string[] }>("/me/2fa/enable", { method: "POST", body: { secret: key!.secret, code, password } }),
    onSuccess: refreshMe,
  });

  if (enable.data) {
    return (
      <div className="space-y-4">
        <p className="text-sm">{t("twoFactor.recoveryIntro")}</p>
        <CopyField label={t("twoFactor.recoveryCodes")} value={enable.data.recovery_codes.join("\n")} />
        <Notice tone="warning">{t("twoFactor.recoveryOnce")}</Notice>
        <div className="flex justify-end"><Button variant="primary" onClick={onDone}>{t("twoFactor.saved")}</Button></div>
      </div>
    );
  }
  if (!key) {
    return (
      <div className="space-y-4">
        <p className="text-sm text-muted">{t("twoFactor.intro")}</p>
        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={onDone}>{t("common.cancel")}</Button>
          <Button variant="primary" loading={start.isPending} onClick={() => start.mutate()}>{t("twoFactor.continue")}</Button>
        </div>
      </div>
    );
  }
  return (
    <form className="space-y-4" onSubmit={(e) => { e.preventDefault(); enable.mutate(); }}>
      <p className="text-sm text-muted">{t("twoFactor.scan")}</p>
      <div className="mx-auto size-48 rounded-xl bg-white p-2" dangerouslySetInnerHTML={{ __html: renderSVG(key.url, { border: 1 }) }} role="img" aria-label={t("twoFactor.qrLabel")} />
      <CopyField label={t("twoFactor.manualKey")} value={key.secret} />
      {enable.error && <Notice tone="danger">{enable.error.message}</Notice>}
      <Field label={t("auth.code")}>
        {(id) => <Input id={id} inputMode="numeric" autoComplete="one-time-code" maxLength={7} placeholder="123456" value={code} onChange={(e) => setCode(e.target.value)} />}
      </Field>
      <PasswordField value={password} onChange={setPassword} />
      <div className="flex justify-end gap-2">
        <Button variant="ghost" onClick={onDone}>{t("common.cancel")}</Button>
        <Button variant="primary" type="submit" loading={enable.isPending} disabled={code.replace(/\D/g, "").length !== 6 || !password}>{t("twoFactor.turnOn")}</Button>
      </div>
    </form>
  );
}

function Disable({ onDone }: { onDone: () => void }) {
  const { t } = useTranslation();
  const toast = useToast();
  const [password, setPassword] = useState("");
  const off = useMutation({
    meta: { inline: true }, // error shown in the form
    mutationFn: () => api("/me/2fa/disable", { method: "POST", body: { password } }),
    onSuccess: () => {
      refreshMe();
      toast("success", t("twoFactor.isOff"));
      onDone();
    },
  });
  return (
    <form className="space-y-4" onSubmit={(e) => { e.preventDefault(); off.mutate(); }}>
      <p className="text-sm text-muted">{t("twoFactor.offBody")}</p>
      <PasswordField value={password} onChange={setPassword} error={off.error?.message} />
      <div className="flex justify-end gap-2">
        <Button variant="ghost" onClick={onDone}>{t("common.cancel")}</Button>
        <Button variant="danger" type="submit" loading={off.isPending} disabled={!password}>{t("twoFactor.turnOff")}</Button>
      </div>
    </form>
  );
}
