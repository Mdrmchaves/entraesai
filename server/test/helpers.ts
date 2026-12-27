import { exports } from "cloudflare:workers";

let ipCounter = 0;

export interface Res {
  status: number;
  body: any;
}

/** Chama o worker. Cada chamada usa um IP distinto, salvo se `ip` for informado (testes de rate limit). */
export async function call(
  method: string,
  path: string,
  opts: { token?: string; body?: unknown; raw?: string; ip?: string } = {},
): Promise<Res> {
  const headers: Record<string, string> = {
    "cf-connecting-ip": opts.ip ?? `10.0.${Math.floor(++ipCounter / 250)}.${ipCounter % 250}`,
  };
  if (opts.token) headers.authorization = `Bearer ${opts.token}`;
  let body: string | undefined;
  if (opts.raw !== undefined) body = opts.raw;
  else if (opts.body !== undefined) body = JSON.stringify(opts.body);
  if (body !== undefined) headers["content-type"] = "application/json";
  const res = await exports.default.fetch(new Request(`https://sync.test${path}`, { method, headers, body }));
  const text = await res.text();
  return { status: res.status, body: text ? JSON.parse(text) : null };
}

export const VERIFIER = "v".repeat(43);

export function hlc(ms: number, counter = 0, device = "devA"): string {
  return `${String(ms).padStart(15, "0")}-${String(counter).padStart(6, "0")}-${device}`;
}

export function rec(key: string, kind: string, h: string, blob = "AAEC") {
  return { key, kind, hlc: h, blob };
}

export interface Budget {
  budgetId: string;
  deviceId: string;
  token: string;
}

export async function createBudget(name = "Dono"): Promise<Budget> {
  const r = await call("POST", "/v1/budgets", { body: { deviceName: name, recoveryVerifier: VERIFIER } });
  if (r.status !== 201) throw new Error(`createBudget falhou: ${r.status}`);
  return { budgetId: r.body.budgetId, deviceId: r.body.deviceId, token: r.body.deviceToken };
}

export async function joinMember(b: Budget, name = "Membro"): Promise<{ deviceId: string; token: string }> {
  const inv = await call("POST", "/v1/invites", { token: b.token });
  const r = await call("POST", `/v1/budgets/${b.budgetId}/join`, {
    body: { inviteCode: inv.body.inviteCode, deviceName: name },
  });
  if (r.status !== 201) throw new Error(`join falhou: ${r.status}`);
  return { deviceId: r.body.deviceId, token: r.body.deviceToken };
}

export const sync = (token: string, since: number, records: unknown[] = []) =>
  call("POST", "/v1/sync", { token, body: { since, records } });
