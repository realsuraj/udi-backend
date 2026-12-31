CREATE TABLE tnv_trackers.account_policy (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  auto_approve BOOLEAN NOT NULL DEFAULT FALSE,
  changed_by VARCHAR(36)
);
INSERT INTO tnv_trackers.account_policy(id) VALUES (1);

CREATE TABLE tnv_trackers.account_requests (
  id VARCHAR(36) PRIMARY KEY,
  login VARCHAR(120) NOT NULL,
  pending_login VARCHAR(120) UNIQUE,
  display_name VARCHAR(160) NOT NULL,
  role VARCHAR(20) NOT NULL CHECK (role IN ('HO','ASM','BRAND_MANAGER')),
  password_hash VARCHAR(100),
  status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','APPROVED','AUTO_APPROVED','REJECTED')),
  requested_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  decided_by VARCHAR(36),
  decided_at TIMESTAMP WITH TIME ZONE,
  CHECK ((status='PENDING' AND pending_login IS NOT NULL AND password_hash IS NOT NULL)
      OR (status<>'PENDING' AND pending_login IS NULL AND password_hash IS NULL))
);
