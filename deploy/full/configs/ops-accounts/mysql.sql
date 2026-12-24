CREATE USER IF NOT EXISTS 'kailash_ops'@'%' IDENTIFIED BY '__MYSQL_OPS_PASSWORD__';
GRANT SELECT (user, host) ON mysql.user TO 'kailash_ops'@'%';
GRANT ALL PRIVILEGES ON `kg-%`.* TO 'kailash_ops'@'%' WITH GRANT OPTION;
GRANT CREATE USER ON *.* TO 'kailash_ops'@'%';
GRANT SHOW_ROUTINE ON *.* TO 'kailash_ops'@'%';
FLUSH PRIVILEGES;
