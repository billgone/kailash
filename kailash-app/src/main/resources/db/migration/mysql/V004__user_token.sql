CREATE TABLE ka_user (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  username      VARCHAR(64)  NOT NULL,
  nick_name     VARCHAR(64)  NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role          VARCHAR(16)  NOT NULL,
  created_at    DATETIME(6)  NOT NULL,
  updated_at    DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_ka_user_username UNIQUE (username),
  CONSTRAINT uk_ka_user_nick_name UNIQUE (nick_name)
);
CREATE TABLE ka_token (
  token_hash   VARCHAR(64) NOT NULL,
  user_id      BIGINT      NOT NULL,
  created_at   DATETIME(6) NOT NULL,
  expires_at   DATETIME(6) NOT NULL,
  revoked_at   DATETIME(6) NULL,
  PRIMARY KEY (token_hash),
  INDEX idx_ka_token_user (user_id)
);
