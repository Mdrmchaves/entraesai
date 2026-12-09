import { HttpError, type Env } from "./util";

const HOUR = 60 * 60 * 1000;

/**
 * Contador por janela fixa, atômico (um único UPSERT ... RETURNING).
 * Lança 429 quando o limite da janela é ultrapassado.
 */
export async function rateLimit(env: Env, bucket: string, limit: number, windowMs = HOUR): Promise<void> {
  const now = Date.now();
  const row = await env.DB.prepare(
    `INSERT INTO rate_limits (bucket, window_start, count) VALUES (?1, ?2, 1)
     ON CONFLICT(bucket) DO UPDATE SET
       count = CASE WHEN window_start + ?3 <= ?2 THEN 1 ELSE count + 1 END,
       window_start = CASE WHEN window_start + ?3 <= ?2 THEN ?2 ELSE window_start END
     RETURNING count`,
  )
    .bind(bucket, now, windowMs)
    .first<{ count: number }>();
  if (!row || row.count > limit) {
    throw new HttpError(429, "rate_limited", "Muitas tentativas. Tente novamente mais tarde.");
  }
}
