#!/bin/bash
# Executed by the MySQL image only when its dedicated volume is empty.
set -eo pipefail
case "$ORDER_READER_PASSWORD" in
  ''|*[!a-zA-Z0-9]*) echo "Expected an alphanumeric local demo password" >&2; exit 1 ;;
esac
MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --default-character-set=utf8mb4 -uroot <<SQL
USE order_agent_meta;
SOURCE /seed/schema.sql;
CREATE DATABASE order_demo CHARACTER SET utf8mb4;
USE order_demo;
SOURCE /seed/product_schema.sql;
SOURCE /seed/product_data.sql;
SOURCE /boundary-orders.sql;
CREATE USER 'order_reader'@'%' IDENTIFIED BY '$ORDER_READER_PASSWORD';
GRANT SELECT ON order_demo.* TO 'order_reader'@'%';
SQL
