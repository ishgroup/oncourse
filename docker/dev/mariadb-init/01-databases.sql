-- Extra DB for Willow later (same MariaDB host, separate schema).
CREATE DATABASE IF NOT EXISTS willow_dev CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
GRANT ALL PRIVILEGES ON willow_dev.* TO 'maria'@'%';
FLUSH PRIVILEGES;
