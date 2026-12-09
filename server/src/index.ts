// Servidor de sincronização do Entra&Sai. Burro de propósito: guarda blobs cifrados,
// autentica, aplica papéis e "vence o HLC maior". Não conhece regra do app.
import { authenticate, newToken, requireOwner, type AuthDevice } from "./auth";
import { rateLimit } from "./ratelimit";
import { handleSync } from "./sync";
import {
  bad,
  clientIp,
  errorResponse,
  HttpError,
  json,
  randomBase64Url,
  readJson,
  safeEqual,
  sha256Hex,
  str,
  type Env,
} from "./util";

const INVITE_TTL_MS = 10 * 60 * 1000;
const ID_RE = /^[A-Za-z0-9-]{1,64}$/;

function notFound(): HttpError {
  return new HttpError(404, "not_found", "Não encontrado.");
}

async function createBudget(req: Request, env: Env): Promise<Response> {
  await rateLimit(env, `create:${clientIp(req)}`, 10);
  const b = await readJson(req);
  const deviceName = str(b.deviceName, "deviceName", 1, 100);
  const verifier = str(b.recoveryVerifier, "recoveryVerifier", 43, 128);
  const budgetId = crypto.randomUUID();
  const deviceId = crypto.randomUUID();
  const { token, hash } = await newToken();
  const now = Date.now();
  await env.DB.batch([
    env.DB.prepare("INSERT INTO budgets (id, created_at, recovery_hash, seq) VALUES (?1, ?2, ?3, 0)").bind(
      budgetId,
      now,
      await sha256Hex(verifier),
    ),
    env.DB.prepare(
      "INSERT INTO devices (id, budget_id, token_hash, name, role, created_at) VALUES (?1, ?2, ?3, ?4, 'owner', ?5)",
    ).bind(deviceId, budgetId, hash, deviceName, now),
  ]);
  return json({ budgetId, deviceId, deviceToken: token }, 201);
}

async function createInvite(env: Env, dev: AuthDevice): Promise<Response> {
  requireOwner(dev);
  const code = randomBase64Url(16);
  const expiresAt = Date.now() + INVITE_TTL_MS;
  await env.DB.prepare("INSERT INTO invites (code_hash, budget_id, expires_at) VALUES (?1, ?2, ?3)")
    .bind(await sha256Hex(code), dev.budgetId, expiresAt)
    .run();
  return json({ inviteCode: code, expiresAt }, 201);
}

async function join(req: Request, env: Env, budgetId: string): Promise<Response> {
  await rateLimit(env, `join-ip:${clientIp(req)}`, 10);
  await rateLimit(env, `join-budget:${budgetId}`, 10);
  const b = await readJson(req);
  const code = str(b.inviteCode, "inviteCode", 1, 100);
  const deviceName = str(b.deviceName, "deviceName", 1, 100);
  const deviceId = crypto.randomUUID();
  const { token, hash } = await newToken();
  const now = Date.now();
  // Consome o convite e cria o aparelho na mesma transação; o segundo comando só age se o primeiro consumiu.
  const [, ins] = await env.DB.batch([
    env.DB.prepare(
      `UPDATE invites SET used_at = ?1
       WHERE code_hash = ?2 AND budget_id = ?3 AND used_at IS NULL AND expires_at > ?1`,
    ).bind(now, await sha256Hex(code), budgetId),
    env.DB.prepare(
      `INSERT INTO devices (id, budget_id, token_hash, name, role, created_at)
       SELECT ?1, ?2, ?3, ?4, 'member', ?5 WHERE changes() > 0`,
    ).bind(deviceId, budgetId, hash, deviceName, now),
  ]);
  if (!ins || ins.meta.changes === 0) throw notFound();
  return json({ deviceId, deviceToken: token, role: "member" }, 201);
}

async function recover(req: Request, env: Env, budgetId: string): Promise<Response> {
  await rateLimit(env, `recover-ip:${clientIp(req)}`, 5);
  await rateLimit(env, `recover-budget:${budgetId}`, 5);
  const b = await readJson(req);
  const verifier = str(b.recoveryVerifier, "recoveryVerifier", 43, 128);
  const deviceName = str(b.deviceName, "deviceName", 1, 100);
  const row = await env.DB.prepare("SELECT recovery_hash FROM budgets WHERE id = ?1")
    .bind(budgetId)
    .first<{ recovery_hash: string }>();
  const given = await sha256Hex(verifier);
  if (!row || !safeEqual(row.recovery_hash, given)) throw notFound();
  const deviceId = crypto.randomUUID();
  const { token, hash } = await newToken();
  const now = Date.now();
  await env.DB.batch([
    env.DB.prepare(
      "UPDATE devices SET revoked_at = ?1 WHERE budget_id = ?2 AND role = 'owner' AND revoked_at IS NULL",
    ).bind(now, budgetId),
    env.DB.prepare(
      "INSERT INTO devices (id, budget_id, token_hash, name, role, created_at) VALUES (?1, ?2, ?3, ?4, 'owner', ?5)",
    ).bind(deviceId, budgetId, hash, deviceName, now),
  ]);
  return json({ deviceId, deviceToken: token, role: "owner" }, 201);
}

async function listDevices(env: Env, dev: AuthDevice): Promise<Response> {
  const rs = await env.DB.prepare(
    "SELECT id, name, role, created_at, revoked_at FROM devices WHERE budget_id = ?1 ORDER BY created_at, id",
  )
    .bind(dev.budgetId)
    .all<{ id: string; name: string; role: string; created_at: number; revoked_at: number | null }>();
  return json({
    devices: rs.results.map((d) => ({
      id: d.id,
      name: d.name,
      role: d.role,
      createdAt: d.created_at,
      revoked: d.revoked_at !== null,
      me: d.id === dev.id,
    })),
  });
}

async function removeDevice(env: Env, dev: AuthDevice, targetId: string): Promise<Response> {
  const self = targetId === dev.id;
  if (!self && dev.role !== "owner") {
    throw new HttpError(403, "forbidden", "Apenas o dono do orçamento pode remover outros aparelhos.");
  }
  const target = self
    ? { id: dev.id }
    : await env.DB.prepare("SELECT id FROM devices WHERE id = ?1 AND budget_id = ?2 AND revoked_at IS NULL")
        .bind(targetId, dev.budgetId)
        .first<{ id: string }>();
  if (!target) throw notFound();
  if (self && dev.role === "owner") {
    const others = await env.DB.prepare(
      "SELECT COUNT(*) AS n FROM devices WHERE budget_id = ?1 AND role = 'owner' AND revoked_at IS NULL AND id != ?2",
    )
      .bind(dev.budgetId, dev.id)
      .first<{ n: number }>();
    if (!others || others.n === 0) {
      throw new HttpError(409, "last_owner", "Você é o único dono. Transfira a posse antes de sair.");
    }
  }
  await env.DB.prepare("UPDATE devices SET revoked_at = ?1 WHERE id = ?2 AND revoked_at IS NULL")
    .bind(Date.now(), targetId)
    .run();
  return json({ ok: true });
}

async function transferOwnership(env: Env, dev: AuthDevice, targetId: string): Promise<Response> {
  requireOwner(dev);
  if (targetId === dev.id) throw bad("O aparelho de destino deve ser outro.");
  const target = await env.DB.prepare("SELECT id FROM devices WHERE id = ?1 AND budget_id = ?2 AND revoked_at IS NULL")
    .bind(targetId, dev.budgetId)
    .first<{ id: string }>();
  if (!target) throw notFound();
  await env.DB.batch([
    env.DB.prepare("UPDATE devices SET role = 'owner' WHERE id = ?1").bind(targetId),
    env.DB.prepare("UPDATE devices SET role = 'member' WHERE id = ?1").bind(dev.id),
  ]);
  return json({ ok: true });
}

async function route(req: Request, env: Env): Promise<Response> {
  const url = new URL(req.url);
  const path = url.pathname.replace(/\/+$/, "");
  const m = req.method;
  let r: RegExpExecArray | null;

  if (path === "/v1/health" && m === "GET") return json({ ok: true });
  if (path === "/v1/budgets" && m === "POST") return createBudget(req, env);
  if ((r = /^\/v1\/budgets\/([^/]+)\/join$/.exec(path)) && m === "POST") {
    return ID_RE.test(r[1]!) ? join(req, env, r[1]!) : Promise.reject(notFound());
  }
  if ((r = /^\/v1\/budgets\/([^/]+)\/recover$/.exec(path)) && m === "POST") {
    return ID_RE.test(r[1]!) ? recover(req, env, r[1]!) : Promise.reject(notFound());
  }
  if (path === "/v1/invites" && m === "POST") return createInvite(env, await authenticate(req, env));
  if (path === "/v1/sync" && m === "POST") return handleSync(req, env, await authenticate(req, env));
  if (path === "/v1/devices" && m === "GET") return listDevices(env, await authenticate(req, env));
  if ((r = /^\/v1\/devices\/([^/]+)$/.exec(path)) && m === "DELETE") {
    const dev = await authenticate(req, env);
    return removeDevice(env, dev, r[1]!);
  }
  if ((r = /^\/v1\/devices\/([^/]+)\/transfer-ownership$/.exec(path)) && m === "POST") {
    const dev = await authenticate(req, env);
    return transferOwnership(env, dev, r[1]!);
  }
  throw notFound();
}

export default {
  async fetch(req: Request, env: Env): Promise<Response> {
    try {
      return await route(req, env);
    } catch (e) {
      if (e instanceof HttpError) return errorResponse(e);
      // Nunca logar corpo, token nem código; só o tipo do erro.
      console.error("erro interno", e instanceof Error ? e.name : "desconhecido");
      return json({ error: "internal", message: "Erro interno." }, 500);
    }
  },
} satisfies ExportedHandler<Env>;
