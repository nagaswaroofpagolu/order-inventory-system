-- Run once as a MySQL account with administration permissions.
-- Use a dedicated local MySQL user in production-like demos; never commit credentials.
CREATE DATABASE IF NOT EXISTS stockpilot_v4 CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS stockpilot_v4_test CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
-- Grant a chosen local user privileges only on these two databases using MySQL Workbench.
