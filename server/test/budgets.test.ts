import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { call, createBudget, joinMember, VERIFIER } from "./helpers";

async function sha256Hex(s: string) {
  const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

describe("saúde e criação", () => {
  it("health sem auth", async () => {
    const r = await call("GET", "/v1/health");
    expect(r).toEqual({ status: 200, body: { ok: true } });
  });

  it("cria orçamento e guarda só o hash do token", async () => {
    const b = await createBudget();
    expect(b.token.length).toBeGreaterThanOrEqual(43);
    const row = await env.DB.prepare("SELECT token_hash, role FROM devices WHERE id = ?").bind(b.deviceId).first<any>();
    expect(row.role).toBe("owner");
    expect(row.token_hash).toBe(await sha256Hex(b.token));
    expect(row.token_hash).not.toBe(b.token);
  });

  it("valida o corpo da criação", async () => {
    const r = await call("POST", "/v1/budgets", { body: { deviceName: "x", recoveryVerifier: "curto" } });
    expect(r.status).toBe(400);
    const r2 = await call("POST", "/v1/budgets", { raw: "não é json" });
    expect(r2.status).toBe(400);
  });

  it("rate limit na criação por IP", async () => {
    let last = 0;
    for (let i = 0; i < 11; i++) {
      last = (await call("POST", "/v1/budgets", { ip: "9.9.9.9", body: { deviceName: "x", recoveryVerifier: VERIFIER } })).status;
    }
    expect(last).toBe(429);
  });

  it("rotas sem auth são 401 e desconhecidas 404", async () => {
    expect((await call("GET", "/v1/devices")).status).toBe(401);
    expect((await call("GET", "/v1/nada")).status).toBe(404);
  });
});

describe("convites e entrada", () => {
  it("dono convida, membro entra; membro não convida", async () => {
    const b = await createBudget();
    const inv = await call("POST", "/v1/invites", { token: b.token });
    expect(inv.status).toBe(201);
    expect(inv.body.expiresAt).toBeGreaterThan(Date.now());
    const j = await call("POST", `/v1/budgets/${b.budgetId}/join`, {
      body: { inviteCode: inv.body.inviteCode, deviceName: "Esposa" },
    });
    expect(j.status).toBe(201);
    expect(j.body.role).toBe("member");
    const again = await call("POST", "/v1/invites", { token: j.body.deviceToken });
    expect(again.status).toBe(403);
  });

  it("reuso do convite = 404", async () => {
    const b = await createBudget();
    const inv = await call("POST", "/v1/invites", { token: b.token });
    const body = { inviteCode: inv.body.inviteCode, deviceName: "A" };
    expect((await call("POST", `/v1/budgets/${b.budgetId}/join`, { body })).status).toBe(201);
    expect((await call("POST", `/v1/budgets/${b.budgetId}/join`, { body })).status).toBe(404);
  });

  it("convite expirado = 404", async () => {
    const b = await createBudget();
    const inv = await call("POST", "/v1/invites", { token: b.token });
    await env.DB.prepare("UPDATE invites SET expires_at = ?").bind(Date.now() - 1000).run();
    const r = await call("POST", `/v1/budgets/${b.budgetId}/join`, { body: { inviteCode: inv.body.inviteCode, deviceName: "A" } });
    expect(r.status).toBe(404);
  });

  it("código errado e convite de outro orçamento = 404", async () => {
    const b = await createBudget();
    const other = await createBudget();
    const inv = await call("POST", "/v1/invites", { token: other.token });
    const wrong = await call("POST", `/v1/budgets/${b.budgetId}/join`, { body: { inviteCode: "errado", deviceName: "A" } });
    const cross = await call("POST", `/v1/budgets/${b.budgetId}/join`, { body: { inviteCode: inv.body.inviteCode, deviceName: "A" } });
    expect(wrong.status).toBe(404);
    expect(cross.status).toBe(404);
    expect(cross.body).toEqual(wrong.body);
    // o convite continua válido no orçamento certo
    const ok = await call("POST", `/v1/budgets/${other.budgetId}/join`, { body: { inviteCode: inv.body.inviteCode, deviceName: "A" } });
    expect(ok.status).toBe(201);
  });

  it("rate limit de tentativas de entrada por orçamento", async () => {
    const b = await createBudget();
    let last = 0;
    for (let i = 0; i < 11; i++) {
      last = (await call("POST", `/v1/budgets/${b.budgetId}/join`, { body: { inviteCode: "x", deviceName: "A" } })).status;
    }
    expect(last).toBe(429);
  });
});

describe("aparelhos", () => {
  it("lista com me e revogados", async () => {
    const b = await createBudget("Dono");
    const m = await joinMember(b, "Membro");
    const r = await call("GET", "/v1/devices", { token: m.token });
    expect(r.status).toBe(200);
    expect(r.body.devices).toHaveLength(2);
    expect(r.body.devices.find((d: any) => d.me).id).toBe(m.deviceId);
  });

  it("dono remove membro; token do membro passa a dar 401", async () => {
    const b = await createBudget();
    const m = await joinMember(b);
    expect((await call("DELETE", `/v1/devices/${m.deviceId}`, { token: b.token })).status).toBe(200);
    expect((await call("GET", "/v1/devices", { token: m.token })).status).toBe(401);
    const list = await call("GET", "/v1/devices", { token: b.token });
    expect(list.body.devices.find((d: any) => d.id === m.deviceId).revoked).toBe(true);
  });

  it("membro sai, mas não remove outros", async () => {
    const b = await createBudget();
    const m = await joinMember(b);
    expect((await call("DELETE", `/v1/devices/${b.deviceId}`, { token: m.token })).status).toBe(403);
    expect((await call("DELETE", `/v1/devices/${m.deviceId}`, { token: m.token })).status).toBe(200);
    expect((await call("GET", "/v1/devices", { token: m.token })).status).toBe(401);
  });

  it("dono único não sai (409)", async () => {
    const b = await createBudget();
    const r = await call("DELETE", `/v1/devices/${b.deviceId}`, { token: b.token });
    expect(r.status).toBe(409);
    expect((await call("GET", "/v1/devices", { token: b.token })).status).toBe(200);
  });

  it("não remove aparelho de outro orçamento", async () => {
    const a = await createBudget();
    const o = await createBudget();
    expect((await call("DELETE", `/v1/devices/${o.deviceId}`, { token: a.token })).status).toBe(404);
    expect((await call("GET", "/v1/devices", { token: o.token })).status).toBe(200);
  });

  it("transfere a posse; depois o antigo dono já pode sair", async () => {
    const b = await createBudget();
    const m = await joinMember(b);
    expect((await call("POST", `/v1/devices/${m.deviceId}/transfer-ownership`, { token: m.token })).status).toBe(403);
    expect((await call("POST", `/v1/devices/${m.deviceId}/transfer-ownership`, { token: b.token })).status).toBe(200);
    // antigo dono virou membro: não convida
    expect((await call("POST", "/v1/invites", { token: b.token })).status).toBe(403);
    expect((await call("POST", "/v1/invites", { token: m.token })).status).toBe(201);
    expect((await call("DELETE", `/v1/devices/${b.deviceId}`, { token: b.token })).status).toBe(200);
  });

  it("transferência recusa alvo revogado ou de outro orçamento", async () => {
    const b = await createBudget();
    const m = await joinMember(b);
    const o = await createBudget();
    await call("DELETE", `/v1/devices/${m.deviceId}`, { token: b.token });
    expect((await call("POST", `/v1/devices/${m.deviceId}/transfer-ownership`, { token: b.token })).status).toBe(404);
    expect((await call("POST", `/v1/devices/${o.deviceId}/transfer-ownership`, { token: b.token })).status).toBe(404);
  });
});

describe("recuperação", () => {
  it("verificador certo cria dono novo e revoga o antigo", async () => {
    const b = await createBudget();
    const r = await call("POST", `/v1/budgets/${b.budgetId}/recover`, { body: { recoveryVerifier: VERIFIER, deviceName: "Novo" } });
    expect(r.status).toBe(201);
    expect(r.body.role).toBe("owner");
    expect((await call("GET", "/v1/devices", { token: b.token })).status).toBe(401);
    const list = await call("GET", "/v1/devices", { token: r.body.deviceToken });
    expect(list.body.devices.filter((d: any) => !d.revoked)).toHaveLength(1);
  });

  it("verificador errado = 404", async () => {
    const b = await createBudget();
    const r = await call("POST", `/v1/budgets/${b.budgetId}/recover`, { body: { recoveryVerifier: "x".repeat(43), deviceName: "Novo" } });
    expect(r.status).toBe(404);
    expect((await call("GET", "/v1/devices", { token: b.token })).status).toBe(200);
  });

  it("rate limit estoura em 429", async () => {
    const b = await createBudget();
    const out: number[] = [];
    for (let i = 0; i < 6; i++) {
      out.push((await call("POST", `/v1/budgets/${b.budgetId}/recover`, { body: { recoveryVerifier: "x".repeat(43), deviceName: "N" } })).status);
    }
    expect(out.slice(0, 5)).toEqual([404, 404, 404, 404, 404]);
    expect(out[5]).toBe(429);
  });
});
