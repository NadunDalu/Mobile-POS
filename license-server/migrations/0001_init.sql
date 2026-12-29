CREATE TABLE shops (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  owner_name TEXT NOT NULL DEFAULT '',
  phone TEXT NOT NULL DEFAULT '',
  backup_email TEXT NOT NULL,
  notes TEXT NOT NULL DEFAULT '',
  plan TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'suspended')),
  max_devices INTEGER NOT NULL DEFAULT 1,
  expires_at INTEGER NOT NULL,
  code_hash TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE TABLE devices (
  shop_id TEXT NOT NULL REFERENCES shops(id),
  id TEXT NOT NULL,
  public_key TEXT NOT NULL,
  name TEXT NOT NULL,
  app_version TEXT NOT NULL,
  activated_at INTEGER NOT NULL,
  last_seen_at INTEGER NOT NULL,
  last_backup_at INTEGER,
  PRIMARY KEY (shop_id, id)
);

CREATE TABLE payments (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  shop_id TEXT NOT NULL REFERENCES shops(id),
  at INTEGER NOT NULL,
  months INTEGER NOT NULL,
  amount REAL NOT NULL,
  note TEXT NOT NULL DEFAULT '',
  expires_at INTEGER NOT NULL
);
CREATE INDEX payments_shop ON payments(shop_id, at);

CREATE TABLE events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  shop_id TEXT NOT NULL REFERENCES shops(id),
  at INTEGER NOT NULL,
  type TEXT NOT NULL,
  detail TEXT NOT NULL DEFAULT ''
);
CREATE INDEX events_shop ON events(shop_id, at);

CREATE TABLE auth_failures (
  key TEXT PRIMARY KEY,
  window_start INTEGER NOT NULL,
  count INTEGER NOT NULL
);
