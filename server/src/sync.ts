import type { AuthDevice } from "./auth";
import { bad, json, readJson, type Env } from "./util";

const KINDS = ["plan", "installment", "data", "proposal"] as const;
// deviceId pode ser vazio: o HLC mínimo (baseline do seed) é "000000000000000-000000-".
const HLC_RE = /^\d{15}-\d{6}-[A-Za-z0-9-]{0,64}$/;
const B64_RE = /^[A-Za-z0-9+/_-]*={0,2}$/;
const MAX_RECORDS = 500;
const MAX_BLOB_BYTES = 64 * 1024;
const MAX_FUTURE_MS = 24 * 60 * 60 * 1000;

interface Incoming {
  key: string;
  kind: string;
  hlc: string;
  blob: string;
}

/** Tamanho decodificado de um base64 (aceita base64 padrão e url, com ou sem padding). */
function decodedSize(b64: string): number {
  const len = b64.replace(/=+$/, "").length;
  return Math.floor((len * 3) / 4);
}

function parseRecords(raw: unknown): Incoming[] {
  if (!Array.isArray(raw) || raw.length > MAX_RECORDS) throw bad("Campo inválido: records.");
  return raw.map((r) => {
    if (typeof r !== "object" || r === null) throw bad("Registro inválido.");
    const { key, kind, hlc, blob } = r as Record<string, unknown>;
    if (typeof key !== "string" || key.length < 1 || key.length > 300) throw bad("Registro com key inválida.");
    if (typeof kind !== "string" || !(KINDS as readonly string[]).includes(kind)) throw bad("Registro com kind inválido.");
    if (typeof hlc !== "string" || !HLC_RE.test(hlc)) throw bad("Registro com hlc inválido.");
    if (typeof blob !== "string" || !B64_RE.test(blob) || decodedSize(blob) > MAX_BLOB_BYTES) {
      throw bad("Registro com blob inválido.");
    }
    return { key, kind, hlc, blob };
  });
}

export async function handleSync(req: Request, env: Env, dev: AuthDevice): Promise<Response> {
  const body = await readJson(req);
  const since = body.since;
  if (typeof since !== "number" || !Number.isInteger(since) || since < 0) throw bad("Campo inválido: since.");
  const incoming = parseRecords(body.records);

  const accepted: string[] = [];
  const rejected: { key: string; reason: string }[] = [];

  if (incoming.length > 0) {
    // Estado atual (hlc e kind) das chaves enviadas, em blocos por limite de variáveis do D1.
    const current = new Map<string, { hlc: string; kind: string }>();
    const keys = [...new Set(incoming.map((r) => r.key))];
    for (let i = 0; i < keys.length; i += 50) {
      const chunk = keys.slice(i, i + 50);
      const ph = chunk.map((_, j) => `?${j + 2}`).join(",");
      const rs = await env.DB.prepare(
        `SELECT record_key, hlc, kind FROM records WHERE budget_id = ?1 AND record_key IN (${ph})`,
      )
        .bind(dev.budgetId, ...chunk)
        .all<{ record_key: string; hlc: string; kind: string }>();
      for (const r of rs.results) current.set(r.record_key, { hlc: r.hlc, kind: r.kind });
    }

    const maxWallMs = Date.now() + MAX_FUTURE_MS;
    const stmts: D1PreparedStatement[] = [];
    const written: string[] = [];
    for (const r of incoming) {
      if (dev.role === "member" && r.kind === "plan") {
        rejected.push({ key: r.key, reason: "forbidden" });
        continue;
      }
      if (Number(r.hlc.slice(0, 15)) > maxWallMs) {
        rejected.push({ key: r.key, reason: "clock" });
        continue;
      }
      const cur = current.get(r.key);
      if (cur && cur.kind !== r.kind) {
        rejected.push({ key: r.key, reason: "kind" });
        continue;
      }
      if (cur && cur.hlc >= r.hlc) {
        rejected.push({ key: r.key, reason: "stale" });
        continue;
      }
      current.set(r.key, { hlc: r.hlc, kind: r.kind });
      // O seq sobe e é lido dentro do mesmo batch (transacional): único e crescente por orçamento.
      // A cláusula WHERE do upsert protege contra corrida com outra requisição.
      stmts.push(env.DB.prepare("UPDATE budgets SET seq = seq + 1 WHERE id = ?1").bind(dev.budgetId));
      stmts.push(
        env.DB.prepare(
          `INSERT INTO records (budget_id, record_key, kind, hlc, blob, seq, device_id)
           VALUES (?1, ?2, ?3, ?4, ?5, (SELECT seq FROM budgets WHERE id = ?1), ?6)
           ON CONFLICT(budget_id, record_key) DO UPDATE SET
             hlc = excluded.hlc, blob = excluded.blob, seq = excluded.seq, device_id = excluded.device_id
           WHERE excluded.hlc > records.hlc AND records.kind = excluded.kind`,
        ).bind(dev.budgetId, r.key, r.kind, r.hlc, r.blob, dev.id),
      );
      written.push(r.key);
    }
    if (stmts.length > 0) {
      // Limite do D1: 1000 consultas por invocação; 500 registros * 2 = 1000.
      const results = await env.DB.batch(stmts);
      written.forEach((key, i) => {
        const changes = results[i * 2 + 1]?.meta.changes ?? 0;
        if (changes > 0) accepted.push(key);
        else rejected.push({ key, reason: "stale" });
      });
    }
  }

  const rows = await env.DB.prepare(
    `SELECT record_key, kind, hlc, blob, seq FROM records
     WHERE budget_id = ?1 AND seq > ?2 ORDER BY seq ASC LIMIT ?3`,
  )
    .bind(dev.budgetId, since, MAX_RECORDS + 1)
    .all<{ record_key: string; kind: string; hlc: string; blob: string; seq: number }>();
  const more = rows.results.length > MAX_RECORDS;
  const page = rows.results.slice(0, MAX_RECORDS);
  return json({
    accepted,
    rejected,
    records: page.map((r) => ({ key: r.record_key, kind: r.kind, hlc: r.hlc, blob: r.blob, seq: r.seq })),
    seq: page.length > 0 ? page[page.length - 1]!.seq : since,
    more,
  });
}

