// Tipos dos bindings usados nos testes.
declare namespace Cloudflare {
  interface Env {
    DB: D1Database;
    TEST_MIGRATIONS: import("@cloudflare/vitest-plugin").D1Migration[];
  }
  interface Exports {
    default: { fetch(req: Request): Promise<Response> };
  }
}
