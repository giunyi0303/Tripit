-- Schema only: apply once to an EMPTY Railway MySQL database. No user data or credentials.

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admin_moderation_events` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `product_id` bigint DEFAULT NULL,
  `member_id` bigint DEFAULT NULL,
  `action` varchar(24) NOT NULL,
  `reason` varchar(500) NOT NULL,
  `actor_login_id` varchar(50) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_admin_events_product` (`product_id`,`id`),
  KEY `idx_admin_events_member` (`member_id`,`id`),
  CONSTRAINT `admin_moderation_events_ibfk_1` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`) ON DELETE CASCADE,
  CONSTRAINT `admin_moderation_events_ibfk_2` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_call_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `request_id` varchar(64) NOT NULL,
  `member_id` bigint NOT NULL,
  `call_type` varchar(20) NOT NULL,
  `prompt_version` varchar(64) NOT NULL,
  `model` varchar(100) NOT NULL,
  `input_tokens` int DEFAULT NULL,
  `output_tokens` int DEFAULT NULL,
  `latency_ms` int NOT NULL,
  `success` tinyint(1) NOT NULL,
  `validation_error` varchar(500) DEFAULT NULL,
  `fallback` tinyint(1) NOT NULL DEFAULT '0',
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_ai_call_logs_request` (`request_id`),
  KEY `member_id` (`member_id`),
  CONSTRAINT `ai_call_logs_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=17 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chat_messages` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `room_id` bigint NOT NULL,
  `sender_id` bigint NOT NULL,
  `body` varchar(1000) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `read_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_chat_messages_room` (`room_id`,`id`),
  KEY `sender_id` (`sender_id`),
  CONSTRAINT `chat_messages_ibfk_1` FOREIGN KEY (`room_id`) REFERENCES `chat_rooms` (`id`),
  CONSTRAINT `chat_messages_ibfk_2` FOREIGN KEY (`sender_id`) REFERENCES `members` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chat_room_departures` (
  `room_id` bigint NOT NULL,
  `member_id` bigint NOT NULL,
  PRIMARY KEY (`room_id`,`member_id`),
  KEY `member_id` (`member_id`),
  CONSTRAINT `chat_room_departures_ibfk_1` FOREIGN KEY (`room_id`) REFERENCES `chat_rooms` (`id`) ON DELETE CASCADE,
  CONSTRAINT `chat_room_departures_ibfk_2` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chat_room_read_cutoffs` (
  `room_id` bigint NOT NULL,
  `member_id` bigint NOT NULL,
  `through_message_id` bigint NOT NULL,
  PRIMARY KEY (`room_id`,`member_id`),
  KEY `member_id` (`member_id`),
  CONSTRAINT `chat_room_read_cutoffs_ibfk_1` FOREIGN KEY (`room_id`) REFERENCES `chat_rooms` (`id`) ON DELETE CASCADE,
  CONSTRAINT `chat_room_read_cutoffs_ibfk_2` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chat_rooms` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `product_id` bigint NOT NULL,
  `buyer_id` bigint NOT NULL,
  `seller_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `product_id` (`product_id`,`buyer_id`),
  KEY `buyer_id` (`buyer_id`),
  KEY `seller_id` (`seller_id`),
  CONSTRAINT `chat_rooms_ibfk_1` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`),
  CONSTRAINT `chat_rooms_ibfk_2` FOREIGN KEY (`buyer_id`) REFERENCES `members` (`id`),
  CONSTRAINT `chat_rooms_ibfk_3` FOREIGN KEY (`seller_id`) REFERENCES `members` (`id`),
  CONSTRAINT `chat_rooms_chk_1` CHECK ((`buyer_id` <> `seller_id`))
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_alert_hits` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `alert_id` bigint NOT NULL,
  `product_id` bigint NOT NULL,
  `notification_id` bigint NOT NULL,
  `check_ms` int NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `hidden_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_course_alert_hits` (`alert_id`,`product_id`),
  KEY `idx_course_alert_hits_notification` (`notification_id`),
  KEY `product_id` (`product_id`),
  CONSTRAINT `course_alert_hits_ibfk_1` FOREIGN KEY (`alert_id`) REFERENCES `course_alerts` (`id`) ON DELETE CASCADE,
  CONSTRAINT `course_alert_hits_ibfk_2` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`),
  CONSTRAINT `course_alert_hits_ibfk_3` FOREIGN KEY (`notification_id`) REFERENCES `notifications` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_alert_runs` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `product_id` bigint NOT NULL,
  `alerts_checked` int NOT NULL,
  `matched` int NOT NULL,
  `elapsed_ms` int NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_course_alert_runs_created` (`created_at`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_alerts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_id` bigint NOT NULL,
  `conditions_json` varchar(2000) NOT NULL,
  `region` varchar(30) DEFAULT NULL,
  `summary` varchar(200) NOT NULL,
  `expires_on` date NOT NULL,
  `active` tinyint(1) NOT NULL DEFAULT '1',
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_course_alerts_waiting` (`active`,`expires_on`,`region`),
  KEY `idx_course_alerts_member` (`member_id`,`created_at`),
  CONSTRAINT `course_alerts_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_fillers` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `content_id` varchar(64) NOT NULL,
  `content_type` varchar(32) NOT NULL,
  `title` varchar(255) NOT NULL,
  `lat` decimal(9,6) DEFAULT NULL,
  `lng` decimal(9,6) DEFAULT NULL,
  `day_no` int NOT NULL,
  `seq` int NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `course_id` (`course_id`,`day_no`,`seq`),
  CONSTRAINT `course_fillers_ibfk_1` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_items` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `product_id` bigint NOT NULL,
  `day_no` int NOT NULL,
  `seq` int NOT NULL,
  `price_snapshot` int NOT NULL,
  `product_version` int NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `course_id` (`course_id`,`day_no`,`seq`),
  KEY `product_id` (`product_id`),
  CONSTRAINT `course_items_ibfk_1` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `course_items_ibfk_2` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `courses` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_id` bigint NOT NULL,
  `title` varchar(150) NOT NULL,
  `start_date` date NOT NULL,
  `end_date` date NOT NULL,
  `people` int NOT NULL,
  `budget` int NOT NULL,
  `total_price` int NOT NULL,
  `score` decimal(8,4) DEFAULT NULL,
  `reason` text,
  `fallback` tinyint(1) NOT NULL DEFAULT '0',
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `member_id` (`member_id`),
  CONSTRAINT `courses_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `electronic_tickets` (
  `product_id` bigint NOT NULL,
  `contents` mediumblob NOT NULL,
  `media_type` varchar(32) NOT NULL DEFAULT 'application/pdf',
  PRIMARY KEY (`product_id`),
  CONSTRAINT `fk_electronic_tickets_product` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `eval_cases` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `sentence` text NOT NULL,
  `expected_json` json NOT NULL,
  `ambiguous` tinyint(1) NOT NULL DEFAULT '0',
  `source` varchar(100) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `eval_results` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `eval_case_id` bigint NOT NULL,
  `prompt_version` varchar(64) NOT NULL,
  `actual_json` json NOT NULL,
  `correct_fields` int NOT NULL,
  `total_fields` int NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `eval_case_id` (`eval_case_id`),
  CONSTRAINT `eval_results_ibfk_1` FOREIGN KEY (`eval_case_id`) REFERENCES `eval_cases` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `hidden_purchase_requests` (
  `request_id` bigint NOT NULL,
  `member_id` bigint NOT NULL,
  `hidden_at` datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (`request_id`,`member_id`),
  KEY `member_id` (`member_id`),
  CONSTRAINT `hidden_purchase_requests_ibfk_1` FOREIGN KEY (`request_id`) REFERENCES `purchase_requests` (`id`) ON DELETE CASCADE,
  CONSTRAINT `hidden_purchase_requests_ibfk_2` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `member_oauth_accounts` (
  `nickname_configured` tinyint(1) NOT NULL DEFAULT '0',
  `provider` varchar(20) NOT NULL,
  `provider_user_id` varchar(100) NOT NULL,
  `member_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`provider`,`provider_user_id`),
  UNIQUE KEY `uq_member_oauth_provider` (`member_id`,`provider`),
  CONSTRAINT `fk_member_oauth_member` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `members` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `login_id` varchar(50) NOT NULL,
  `password_hash` varchar(255) DEFAULT NULL,
  `email` varchar(254) DEFAULT NULL,
  `nickname` varchar(50) NOT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'ACTIVE',
  `created_at` datetime(6) NOT NULL,
  `member_role` varchar(20) NOT NULL DEFAULT 'USER',
  `trading_restricted` tinyint(1) NOT NULL DEFAULT '0',
  `restriction_version` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `login_id` (`login_id`),
  UNIQUE KEY `email` (`email`)
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notifications` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_id` bigint NOT NULL,
  `type` varchar(30) NOT NULL,
  `title` varchar(150) NOT NULL,
  `body` varchar(500) DEFAULT NULL,
  `product_id` bigint DEFAULT NULL,
  `chat_room_id` bigint DEFAULT NULL,
  `course_id` bigint DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `read_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_notifications_inbox` (`member_id`,`read_at`,`created_at`,`id`),
  KEY `product_id` (`product_id`),
  KEY `chat_room_id` (`chat_room_id`),
  KEY `course_id` (`course_id`),
  CONSTRAINT `notifications_ibfk_1` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`),
  CONSTRAINT `notifications_ibfk_2` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`),
  CONSTRAINT `notifications_ibfk_3` FOREIGN KEY (`chat_room_id`) REFERENCES `chat_rooms` (`id`),
  CONSTRAINT `notifications_ibfk_4` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=42 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `posts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `title` varchar(150) NOT NULL,
  `author_name` varchar(50) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `product_evidence_reviews` (
  `product_id` bigint NOT NULL,
  `evidence_reference` varchar(150) NOT NULL,
  `usage_date` date NOT NULL,
  `people` int NOT NULL,
  `transfer_method` varchar(300) NOT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'PENDING',
  `submitted_at` datetime(6) NOT NULL,
  `reviewer_id` bigint DEFAULT NULL,
  `reviewed_at` datetime(6) DEFAULT NULL,
  `review_reason` varchar(500) DEFAULT NULL,
  PRIMARY KEY (`product_id`),
  KEY `fk_product_evidence_reviewer` (`reviewer_id`),
  KEY `idx_product_evidence_queue` (`status`,`submitted_at`),
  CONSTRAINT `fk_product_evidence_product` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`),
  CONSTRAINT `fk_product_evidence_reviewer` FOREIGN KEY (`reviewer_id`) REFERENCES `members` (`id`),
  CONSTRAINT `chk_product_evidence_fields` CHECK (((char_length(trim(`evidence_reference`)) > 0) and (`people` > 0) and (char_length(trim(`transfer_method`)) > 0))),
  CONSTRAINT `chk_product_evidence_review` CHECK ((((`status` = _utf8mb4'PENDING') and (`reviewer_id` is null) and (`reviewed_at` is null) and (`review_reason` is null)) or ((`status` = _utf8mb4'APPROVED') and (`reviewer_id` is not null) and (`reviewed_at` is not null)) or ((`status` in (_utf8mb4'NEEDS_CHANGES',_utf8mb4'REJECTED')) and (`reviewer_id` is not null) and (`reviewed_at` is not null) and (`review_reason` is not null) and (char_length(trim(`review_reason`)) > 0))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `product_tags` (
  `product_id` bigint NOT NULL,
  `tags` varchar(300) NOT NULL,
  `rule_version` int NOT NULL,
  `tagged_at` datetime(6) NOT NULL,
  PRIMARY KEY (`product_id`),
  CONSTRAINT `product_tags_ibfk_1` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `products` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `title` varchar(150) NOT NULL,
  `type` varchar(20) NOT NULL,
  `delivery_method` varchar(20) DEFAULT NULL,
  `region` varchar(30) DEFAULT NULL,
  `region_name` varchar(50) DEFAULT NULL,
  `price` int NOT NULL,
  `original_price` int DEFAULT NULL,
  `thumbnail_url` varchar(500) DEFAULT NULL,
  `usage_start_at` datetime(6) NOT NULL,
  `usage_end_at` datetime(6) NOT NULL,
  `capacity` int NOT NULL,
  `latitude` decimal(9,6) DEFAULT NULL,
  `longitude` decimal(9,6) DEFAULT NULL,
  `status` varchar(20) NOT NULL,
  `sale_ends_at` datetime(6) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `seller_id` bigint DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `admin_stopped` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `fk_products_seller` (`seller_id`),
  KEY `idx_products_home` (`status`,`created_at`,`id`),
  CONSTRAINT `fk_products_seller` FOREIGN KEY (`seller_id`) REFERENCES `members` (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=248 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `purchase_issue_evidence` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `request_id` bigint NOT NULL,
  `media_type` varchar(20) NOT NULL,
  `contents` mediumblob NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_purchase_issue_evidence_request` (`request_id`,`id`),
  CONSTRAINT `purchase_issue_evidence_ibfk_1` FOREIGN KEY (`request_id`) REFERENCES `purchase_issue_reports` (`request_id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `purchase_issue_history` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `request_id` bigint NOT NULL,
  `action` varchar(24) NOT NULL,
  `previous_status` varchar(20) DEFAULT NULL,
  `status` varchar(20) DEFAULT NULL,
  `reason` varchar(500) DEFAULT NULL,
  `amount` int DEFAULT NULL,
  `actor_login_id` varchar(50) DEFAULT NULL,
  `actor_nickname` varchar(50) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_purchase_issue_history_request` (`request_id`,`id`),
  CONSTRAINT `purchase_issue_history_ibfk_1` FOREIGN KEY (`request_id`) REFERENCES `purchase_issue_reports` (`request_id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `purchase_issue_penalties` (
  `request_id` bigint NOT NULL,
  `points` int NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `reversed_reason` varchar(500) DEFAULT NULL,
  `reversed_by` bigint DEFAULT NULL,
  `reversed_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`request_id`),
  KEY `reversed_by` (`reversed_by`),
  CONSTRAINT `purchase_issue_penalties_ibfk_1` FOREIGN KEY (`request_id`) REFERENCES `purchase_issue_reports` (`request_id`) ON DELETE CASCADE,
  CONSTRAINT `purchase_issue_penalties_ibfk_2` FOREIGN KEY (`reversed_by`) REFERENCES `members` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `purchase_issue_photos` (
  `request_id` bigint NOT NULL,
  `photo_number` tinyint unsigned NOT NULL DEFAULT '1',
  `contents` mediumblob NOT NULL,
  `media_type` varchar(32) NOT NULL,
  PRIMARY KEY (`request_id`,`photo_number`),
  CONSTRAINT `fk_purchase_issue_photos_report` FOREIGN KEY (`request_id`) REFERENCES `purchase_issue_reports` (`request_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `purchase_issue_reports` (
  `request_id` bigint NOT NULL,
  `reason` varchar(24) NOT NULL,
  `description` varchar(1000) NOT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'SUBMITTED',
  `created_at` datetime(6) NOT NULL,
  `decision_reason` varchar(500) DEFAULT NULL,
  `seller_response` varchar(1000) DEFAULT NULL,
  PRIMARY KEY (`request_id`),
  CONSTRAINT `fk_purchase_issue_reports_request` FOREIGN KEY (`request_id`) REFERENCES `purchase_requests` (`id`),
  CONSTRAINT `chk_purchase_issue_reports_reason` CHECK ((`reason` in (_utf8mb4'INVALID_RESERVATION',_utf8mb4'ALREADY_USED',_utf8mb4'DIFFERENT_TERMS',_utf8mb4'OTHER')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `purchase_payments` (
  `request_id` bigint NOT NULL,
  `order_id` varchar(64) NOT NULL,
  `amount` int NOT NULL,
  `payment_key` varchar(200) DEFAULT NULL,
  `approved_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`request_id`),
  UNIQUE KEY `order_id` (`order_id`),
  UNIQUE KEY `payment_key` (`payment_key`),
  CONSTRAINT `purchase_payments_ibfk_1` FOREIGN KEY (`request_id`) REFERENCES `purchase_requests` (`id`),
  CONSTRAINT `purchase_payments_chk_1` CHECK ((`amount` > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `purchase_requests` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `product_id` bigint NOT NULL,
  `buyer_id` bigint NOT NULL,
  `seller_id` bigint NOT NULL,
  `price_snapshot` int NOT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'REQUESTED',
  `reservation_expires_at` datetime(6) DEFAULT NULL,
  `transfer_due_at` datetime(6) DEFAULT NULL,
  `transfer_reminded_at` datetime(6) DEFAULT NULL,
  `cancellation_requested_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `active_buyer_id` bigint GENERATED ALWAYS AS ((case when (`status` in (_utf8mb4'REQUESTED',_utf8mb4'ACCEPTED',_utf8mb4'PAID',_utf8mb4'TRANSFERRED')) then `buyer_id` end)) STORED,
  `transferred_at` datetime(6) DEFAULT NULL,
  `completed_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_purchase_requests_active_product_buyer` (`product_id`,`active_buyer_id`),
  KEY `idx_purchase_requests_buyer` (`buyer_id`,`created_at`,`id`),
  KEY `idx_purchase_requests_seller` (`seller_id`,`created_at`,`id`),
  KEY `idx_purchase_transfer_reminder` (`status`,`transfer_reminded_at`,`transfer_due_at`,`id`),
  KEY `idx_purchase_requests_product_buyer` (`product_id`,`buyer_id`,`id`),
  CONSTRAINT `fk_purchase_requests_buyer` FOREIGN KEY (`buyer_id`) REFERENCES `members` (`id`),
  CONSTRAINT `fk_purchase_requests_product` FOREIGN KEY (`product_id`) REFERENCES `products` (`id`),
  CONSTRAINT `fk_purchase_requests_seller` FOREIGN KEY (`seller_id`) REFERENCES `members` (`id`),
  CONSTRAINT `chk_purchase_requests_participants` CHECK ((`buyer_id` <> `seller_id`)),
  CONSTRAINT `chk_purchase_requests_price` CHECK ((`price_snapshot` > 0)),
  CONSTRAINT `chk_purchase_requests_status` CHECK ((`status` in (_utf8mb4'REQUESTED',_utf8mb4'ACCEPTED',_utf8mb4'PAID',_utf8mb4'TRANSFERRED',_utf8mb4'COMPLETED',_utf8mb4'REJECTED',_utf8mb4'CANCELED',_utf8mb4'EXPIRED',_utf8mb4'SOLD_TO_OTHER')))
) ENGINE=InnoDB AUTO_INCREMENT=34 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `purchase_transfers` (
  `request_id` bigint NOT NULL,
  `transfer_details` varchar(1000) NOT NULL,
  PRIMARY KEY (`request_id`),
  CONSTRAINT `fk_purchase_transfers_request` FOREIGN KEY (`request_id`) REFERENCES `purchase_requests` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

