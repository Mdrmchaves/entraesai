import { describe, expect, it } from "vitest";
import { call, createBudget, hlc, joinMember, rec, sync } from "./helpers";

const T = 1_700_000_000_000;

describe("sync", () => {
  it("aceita o HLC minimo (baseline do seed, deviceId vazio)", async () => {
    const b = await createBudget();
    const r = await sync(b.token, 0, [rec("plan/current/settings", "plan", "000000000000000-000000-")]);
    expect(r.status).toBe(200);
    expect(r.body.accepted).toEqual(["plan/current/settings"]);
  });

  it("dono grava plan, devolve registro e seq cresce", async () => {
    const b = await createBudget();
    const r = await sync(b.token, 0, [rec("plan/a", "plan", hlc(T)), rec("plan/b", "plan", hlc(T, 1))]);
    expect(r.status).toBe(200);
    expect(r.body.accepted).toEqual(["plan/a", "plan/b"]);
    expect(r.body.rejected).toEqual([]);
    expect(r.body.records.map((x: any) => x.key)).toEqual(["plan/a", "plan/b"]);
    expect(r.body.seq).toBe(r.body.records[1].seq);
    expect(r.body.records[1].seq).toBeGreaterThan(r.body.records[0].seq);
    expect(r.body.more).toBe(false);
  });

  it("membro grava data/installment/proposal, mas plan é forbidden", async () => {
    const b = await createBudget();
    const m = await joinMember(b);
    const r = await sync(m.token, 0, [
      rec("d/1", "data", hlc(T)),
      rec("i/1", "installment", hlc(T)),
      rec("p/1", "proposal", hlc(T)),
      rec("plan/x", "plan", hlc(T)),
    ]);
    expect(r.body.accepted).toEqual(["d/1", "i/1", "p/1"]);
    expect(r.body.rejected).toEqual([{ key: "plan/x", reason: "forbidden" }]);
  });

  it("hlc menor ou igual é stale; maior substitui", async () => {
    const b = await createBudget();
    await sync(b.token, 0, [rec("k", "data", hlc(T, 5), "AAAA")]);
    const eq = await sync(b.token, 0, [rec("k", "data", hlc(T, 5), "BBBB")]);
    expect(eq.body.rejected).toEqual([{ key: "k", reason: "stale" }]);
    const lower = await sync(b.token, 0, [rec("k", "data", hlc(T, 4), "BBBB")]);
    expect(lower.body.rejected).toEqual([{ key: "k", reason: "stale" }]);
    const higher = await sync(b.token, 0, [rec("k", "data", hlc(T, 6), "CCCC")]);
    expect(higher.body.accepted).toEqual(["k"]);
    expect(higher.body.records).toHaveLength(1);
    expect(higher.body.records[0].blob).toBe("CCCC");
  });

  it("kind diferente do guardado é rejeitado", async () => {
    const b = await createBudget();
    await sync(b.token, 0, [rec("k", "data", hlc(T))]);
    const r = await sync(b.token, 0, [rec("k", "plan", hlc(T, 1))]);
    expect(r.body.rejected).toEqual([{ key: "k", reason: "kind" }]);
  });

  it("pull com since devolve só o novo", async () => {
    const b = await createBudget();
    const first = await sync(b.token, 0, [rec("a", "data", hlc(T))]);
    const second = await sync(b.token, first.body.seq, [rec("b", "data", hlc(T, 1))]);
    expect(second.body.records.map((x: any) => x.key)).toEqual(["b"]);
    const none = await sync(b.token, second.body.seq);
    expect(none.body.records).toEqual([]);
    expect(none.body.seq).toBe(second.body.seq);
    // registro editado volta a aparecer
    const edit = await sync(b.token, second.body.seq, [rec("a", "data", hlc(T, 2))]);
    expect(edit.body.records.map((x: any) => x.key)).toEqual(["a"]);
  });

  it("pagina com more", async () => {
    const b = await createBudget();
    const recs = Array.from({ length: 500 }, (_, i) => rec(`k${i}`, "data", hlc(T, i)));
    await sync(b.token, 0, recs);
    await sync(b.token, 0, [rec("extra1", "data", hlc(T, 600)), rec("extra2", "data", hlc(T, 601))]);
    const p1 = await sync(b.token, 0);
    expect(p1.body.records).toHaveLength(500);
    expect(p1.body.more).toBe(true);
    const p2 = await sync(b.token, p1.body.seq);
    expect(p2.body.records.map((x: any) => x.key)).toEqual(["extra1", "extra2"]);
    expect(p2.body.more).toBe(false);
  });

  it("hlc no futuro (> 24 h) é clock", async () => {
    const b = await createBudget();
    const r = await sync(b.token, 0, [
      rec("fut", "data", hlc(Date.now() + 25 * 3600_000)),
      rec("ok", "data", hlc(Date.now() + 3600_000)),
    ]);
    expect(r.body.rejected).toEqual([{ key: "fut", reason: "clock" }]);
    expect(r.body.accepted).toEqual(["ok"]);
  });

  it("chave repetida na mesma requisição: vale o maior", async () => {
    const b = await createBudget();
    const r = await sync(b.token, 0, [rec("k", "data", hlc(T, 1), "AAAA"), rec("k", "data", hlc(T, 2), "BBBB")]);
    expect(r.body.accepted).toEqual(["k", "k"]);
    expect(r.body.records).toHaveLength(1);
    expect(r.body.records[0].blob).toBe("BBBB");
  });

  it("formato inválido derruba a requisição inteira (400)", async () => {
    const b = await createBudget();
    const bad: unknown[] = [
      rec("k", "data", "hlc-ruim"),
      rec("k", "outro", hlc(T)),
      rec("", "data", hlc(T)),
      rec("k".repeat(301), "data", hlc(T)),
      rec("k", "data", hlc(T), "não é base64!"),
      rec("k", "data", hlc(T), "A".repeat(90_000)),
      { key: "k", kind: "data", hlc: hlc(T) },
    ];
    for (const r of bad) {
      const res = await sync(b.token, 0, [rec("valido", "data", hlc(T)), r]);
      expect(res.status).toBe(400);
    }
    expect((await sync(b.token, -1)).status).toBe(400);
    expect((await call("POST", "/v1/sync", { token: b.token, body: { since: 0 } })).status).toBe(400);
    // nada foi gravado
    expect((await sync(b.token, 0)).body.records).toEqual([]);
  });

  it("mais de 500 registros é 400; corpo > 2 MiB é 413", async () => {
    const b = await createBudget();
    const many = Array.from({ length: 501 }, (_, i) => rec(`k${i}`, "data", hlc(T, i)));
    expect((await sync(b.token, 0, many)).status).toBe(400);
    const huge = await call("POST", "/v1/sync", { token: b.token, raw: JSON.stringify({ since: 0, records: [], pad: "x".repeat(2 * 1024 * 1024) }) });
    expect(huge.status).toBe(413);
  });

  it("token revogado = 401 no sync", async () => {
    const b = await createBudget();
    const m = await joinMember(b);
    await call("DELETE", `/v1/devices/${m.deviceId}`, { token: b.token });
    expect((await sync(m.token, 0)).status).toBe(401);
  });

  it("isolamento entre orçamentos", async () => {
    const a = await createBudget();
    const o = await createBudget();
    await sync(a.token, 0, [rec("segredo", "data", hlc(T), "AAAA")]);
    expect((await sync(o.token, 0)).body.records).toEqual([]);
    // mesma chave em outro orçamento é independente
    const w = await sync(o.token, 0, [rec("segredo", "data", hlc(T, 0), "BBBB")]);
    expect(w.body.accepted).toEqual(["segredo"]);
    expect((await sync(a.token, 0)).body.records[0].blob).toBe("AAAA");
    expect((await sync(o.token, 0)).body.records[0].blob).toBe("BBBB");
    // seq é independente por orçamento
    expect((await sync(a.token, 0)).body.records[0].seq).toBe(1);
  });
});
