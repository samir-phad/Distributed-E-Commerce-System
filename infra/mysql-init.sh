#!/bin/sh
set -eu

for service in identity catalog inventory order payment; do
    mysql --protocol=socket -u root -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE DATABASE \`${service}_db\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER '${service}_app'@'%' IDENTIFIED BY '${MYSQL_ROOT_PASSWORD}_${service}';
GRANT ALL PRIVILEGES ON \`${service}_db\`.* TO '${service}_app'@'%';
SQL
done
