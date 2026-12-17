CREATE TABLE ka_category_enablement (
  id       INTEGER     PRIMARY KEY AUTOINCREMENT,
  category VARCHAR(64) NOT NULL,
  enabled  BOOLEAN     NOT NULL,
  CONSTRAINT uk_ka_category_enablement_category UNIQUE (category)
);
