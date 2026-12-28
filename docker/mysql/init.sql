-- MySQL Initialization for JobPilot-AI Recruiter Outreach & Analytics Ledger
CREATE DATABASE IF NOT EXISTS jobpilot_outreach CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
GRANT ALL PRIVILEGES ON jobpilot_outreach.* TO 'jobpilot'@'%';
FLUSH PRIVILEGES;
