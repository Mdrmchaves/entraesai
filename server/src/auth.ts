import { HttpError, randomBase64Url, sha256Hex, type Env } from "./util";

export interface AuthDevice {
  id: string;
  budgetId: string;
  role: "owner" | "member";
}

/** Gera um token novo; só o hash vai para o banco. */
export async function newToken(): Promise<{ token: string; hash: string }> {
  const token = randomBase64Url(32);
  return { token, hash: await sha256Hex(token) };
}

/** Autentica pelo Bearer token. Aparelho revogado ou desconhecido = 401. */
export async function authenticate(req: Request, env: Env): Promise<AuthDevice> {
  const h = req.headers.get("authorization") ?? "";
  const m = /^Bearer ([A-Za-z0-9_-]{20,100})$/.exec(h);
  if (!m) throw unauthorized();
  const hash = await sha256Hex(m[1]!);
  const row = await env.DB.prepare(
    "SELECT id, budget_id, role FROM devices WHERE token_hash = ?1 AND revoked_at IS NULL",
  )
    .bind(hash)
    .first<{ id: string; budget_id: string; role: "owner" | "member" }>();
  if (!row) throw unauthorized();
  return { id: row.id, budgetId: row.budget_id, role: row.role };
}

function unauthorized(): HttpError {
  return new HttpError(401, "unauthorized", "Não autorizado.");
}

export function requireOwner(d: AuthDevice): void {
  if (d.role !== "owner") {
    throw new HttpError(403, "forbidden", "Apenas o dono do orçamento pode fazer isso.");
  }
}
