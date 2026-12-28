-- MySQL Initialization for AutoApplyJOB Recruiter Outreach & Analytics Ledger
CREATE DATABASE IF NOT EXISTS autoapply_outreach CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
GRANT ALL PRIVILEGES ON autoapply_outreach.* TO 'autoapply'@'%';
FLUSH PRIVILEGES;
