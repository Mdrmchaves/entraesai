# Servidor de sincronização do Entra&Sai

Cloudflare Workers + D1. Guarda só registros cifrados (blob opaco), autentica aparelhos, aplica papéis
(dono/membro) e a regra "vence o HLC maior". Não conhece nenhuma regra do app. Ver decisão 8 em `docs/dominio.md`.

## Desenvolvimento local

```
cd server
npm install
npm run db:migrate:local   # cria o D1 local
npm run dev                # http://localhost:8787/v1/health
```

## Testes

```
npm test          # Vitest + Miniflare (D1 local, sem conta Cloudflare)
npm run typecheck
```

## Deploy (feito uma vez, manualmente)

1. `npx wrangler login`
2. `npx wrangler d1 create entraesai-sync`
3. Colar o `database_id` retornado em `wrangler.toml`
4. `npm run db:migrate:remote`
5. `npm run deploy`

Sem login de usuário e sem CORS (só app nativo). Nunca logar tokens, convites nem blobs.
