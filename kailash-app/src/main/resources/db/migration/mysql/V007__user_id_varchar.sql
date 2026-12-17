ALTER TABLE ka_token MODIFY COLUMN user_id VARCHAR(21) NOT NULL;
ALTER TABLE ka_slot MODIFY COLUMN owner VARCHAR(21) NULL;

CREATE TABLE IF NOT EXISTS ka_user_id_map (
  old_id VARCHAR(21) NOT NULL,
  new_id VARCHAR(21) NOT NULL,
  PRIMARY KEY (old_id)
);
INSERT IGNORE INTO ka_user_id_map (old_id, new_id)
SELECT CAST(id AS CHAR), SUBSTRING(SHA2(CAST(id AS CHAR), 256), 1, 21)
FROM ka_user WHERE id REGEXP '^[0-9]+$' AND CHAR_LENGTH(id) <= 19;

UPDATE ka_token t JOIN ka_user_id_map m ON t.user_id = m.old_id SET t.user_id = m.new_id;
UPDATE ka_slot s JOIN ka_user_id_map m ON s.owner = m.old_id SET s.owner = m.new_id;

ALTER TABLE ka_user
  MODIFY COLUMN id VARCHAR(21) NOT NULL,
  DROP PRIMARY KEY,
  ADD PRIMARY KEY (id);
UPDATE ka_user u JOIN ka_user_id_map m ON u.id = m.old_id SET u.id = m.new_id;

DELETE FROM ka_token WHERE user_id NOT IN (SELECT id FROM ka_user);
DROP TABLE IF EXISTS ka_user_id_map;
