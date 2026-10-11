/**
 * Where the end-to-end tests run and as whom. The password is never committed: it is the bootstrap
 * admin password of the **throwaway** database the backend was started with (W-026).
 */
export const e2eEnv = {
  baseURL: process.env.OAKEBASE_E2E_BASE_URL ?? "http://localhost:3001",
  username: process.env.OAKEBASE_E2E_USERNAME ?? "admin",
  get password(): string {
    const password = process.env.OAKEBASE_E2E_PASSWORD;
    if (!password) {
      throw new Error(
        "OAKEBASE_E2E_PASSWORD is not set — the bootstrap admin password of the throwaway database (web/README.md).",
      );
    }
    return password;
  },
};

/** The signed-in browser state the setup project saves and the tests reuse (git-ignored). */
export const AUTH_STATE = "e2e/.auth/admin.json";
