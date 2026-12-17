CREATE TABLE ka_user (
  id            INTEGER      PRIMARY KEY AUTOINCREMENT,
  username      VARCHAR(64)  NOT NULL,
  nick_name     VARCHAR(64)  NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role          VARCHAR(16)  NOT NULL,
  created_at    TIMESTAMP    NOT NULL,
  updated_at    TIMESTAMP    NOT NULL,
  CONSTRAINT uk_ka_user_username UNIQUE (username),
  CONSTRAINT uk_ka_user_nick_name UNIQUE (nick_name)
);
CREATE TABLE ka_token (
  token_hash   VARCHAR(64) PRIMARY KEY,
  user_id      BIGINT      NOT NULL,
  created_at   TIMESTAMP   NOT NULL,
  expires_at   TIMESTAMP   NOT NULL,
  revoked_at   TIMESTAMP
);
CREATE INDEX idx_ka_token_user ON ka_token(user_id);
