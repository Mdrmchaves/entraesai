-- Esquema do servidor de sincronização. Tempos em ms (epoch).
CREATE TABLE budgets (
  id TEXT PRIMARY KEY,
  created_at INTEGER NOT NULL,
  recovery_hash TEXT NOT NULL,
  seq INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE devices (
  id TEXT PRIMARY KEY,
  budget_id TEXT NOT NULL,
  token_hash TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  role TEXT NOT NULL CHECK (role IN ('owner', 'member')),
  created_at INTEGER NOT NULL,
  revoked_at INTEGER
);
CREATE INDEX idx_devices_budget ON devices (budget_id);

CREATE TABLE invites (
  code_hash TEXT PRIMARY KEY,
  budget_id TEXT NOT NULL,
  expires_at INTEGER NOT NULL,
  used_at INTEGER
);

CREATE TABLE records (
  budget_id TEXT NOT NULL,
  record_key TEXT NOT NULL,
  kind TEXT NOT NULL,
  hlc TEXT NOT NULL,
  blob TEXT NOT NULL,
  seq INTEGER NOT NULL,
  device_id TEXT NOT NULL,
  PRIMARY KEY (budget_id, record_key)
);
CREATE INDEX idx_records_seq ON records (budget_id, seq);

CREATE TABLE rate_limits (
  bucket TEXT PRIMARY KEY,
  window_start INTEGER NOT NULL,
  count INTEGER NOT NULL
);
