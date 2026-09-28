"use client"; // form state, submit, the rate-limit countdown

import { Loader2Icon } from "lucide-react";
import { useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { useForm } from "react-hook-form";
import { FormError } from "@/components/patterns/form-error";
import { FormField } from "@/components/patterns/form-field";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { signIn } from "@/data/api/auth";
import type { ApiError } from "@/data/api/errors";
import { safeNext } from "@/lib/url/safe-next";

/**
 * Two required fields: react-hook-form's own rules are enough. No schema library here — the login
 * page is the first thing everyone loads (budget 150 KiB, performance.md).
 */
type Values = { username: string; password: string };

/** The clock, read only in event handlers and timers — never while rendering. */
const clock = () => Date.now();
const secondsFromNow = (seconds: number) => clock() + seconds * 1000;

/**
 * Sign in (W-024). Wrong credentials keep the username and clear the password; too many attempts
 * count down the backend's `Retry-After`; anything unexpected shows its reference. Success is a
 * full page load into the app, so nothing from the signed-out page lingers.
 */
export function LoginForm() {
  const next = safeNext(useSearchParams().get("next"));
  const form = useForm<Values>({ defaultValues: { username: "", password: "" } });
  const [error, setError] = useState<ApiError | null>(null);
  const [waitUntil, setWaitUntil] = useState<number | null>(null);
  const [now, setNow] = useState(clock);
  const secondsLeft = waitUntil ? Math.max(0, Math.ceil((waitUntil - now) / 1000)) : 0;

  useEffect(() => {
    if (!waitUntil) return;
    const timer = setInterval(() => setNow(clock()), 1000);
    return () => clearInterval(timer);
  }, [waitUntil]);

  async function onSubmit(values: Values) {
    setError(null);
    const result = await signIn(values.username, values.password);
    if (result.ok) {
      window.location.assign(next);
      return;
    }
    const failure = result.error;
    if (failure.code === "IDENTITY.INVALID_CREDENTIALS" || failure.category === "unauthenticated") {
      form.resetField("password");
      form.setError(
        "password",
        { type: "server", message: "The username or password is incorrect." },
        { shouldFocus: true },
      );
      return;
    }
    if (failure.category === "rate_limited") {
      setNow(clock());
      setWaitUntil(secondsFromNow(failure.retryAfter ?? 60));
      return;
    }
    setError(failure);
  }

  const { errors, isSubmitting } = form.formState;
  const blocked = secondsLeft > 0;
  return (
    <Card className="w-full max-w-sm">
      <CardHeader>
        <CardTitle className="text-xl">Oakebase</CardTitle>
        <CardDescription>Sign in to continue</CardDescription>
      </CardHeader>
      <CardContent>
        <form onSubmit={form.handleSubmit(onSubmit)} className="grid gap-4" noValidate>
          {blocked && (
            <p
              role="alert"
              className="rounded-lg bg-status-warning px-3 py-2 text-sm text-status-warning-foreground"
            >
              Too many attempts — wait {secondsLeft} second{secondsLeft === 1 ? "" : "s"}, then try again.
            </p>
          )}
          <FormError error={error ? error.toSnapshot() : null} />
          <FormField label="Username" error={errors.username?.message}>
            {(field) => (
              <Input
                {...field}
                autoComplete="username"
                autoFocus
                {...form.register("username", { validate: (v) => v.trim() !== "" || "Enter your username." })}
              />
            )}
          </FormField>
          <FormField label="Password" error={errors.password?.message}>
            {(field) => (
              <Input
                {...field}
                type="password"
                autoComplete="current-password"
                {...form.register("password", { required: "Enter your password." })}
              />
            )}
          </FormField>
          <Button type="submit" disabled={isSubmitting || blocked} aria-busy={isSubmitting}>
            {isSubmitting && <Loader2Icon className="animate-spin" data-icon="inline-start" />}
            {isSubmitting ? "Signing in…" : "Sign in"}
          </Button>
        </form>
      </CardContent>
    </Card>
  );
}
