CREATE TABLE ka_category_enablement (
  id       BIGINT      NOT NULL AUTO_INCREMENT,
  category VARCHAR(64) NOT NULL,
  enabled  BOOLEAN     NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT uk_ka_category_enablement_category UNIQUE (category)
);
