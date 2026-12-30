-- MySQL 8.4에서 Hibernate가 생성한 초기 스키마.

CREATE TABLE `crawl_candidates` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `address` varchar(255) DEFAULT NULL,
  `category_group_code` varchar(255) DEFAULT NULL,
  `category_name` varchar(255) DEFAULT NULL,
  `collected_at` datetime(6) DEFAULT NULL,
  `distance_meters` int NOT NULL,
  `duplicate_check_result` varchar(255) DEFAULT NULL,
  `duplicate_reason` varchar(255) DEFAULT NULL,
  `keyword` varchar(255) DEFAULT NULL,
  `latitude` double NOT NULL,
  `longitude` double NOT NULL,
  `map_link` varchar(255) DEFAULT NULL,
  `match_score` varchar(255) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `phone` varchar(255) DEFAULT NULL,
  `road_address` varchar(255) DEFAULT NULL,
  `source` varchar(255) DEFAULT NULL,
  `source_id` varchar(255) DEFAULT NULL,
  `source_url` varchar(255) DEFAULT NULL,
  `status` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `crawl_candidate_entity_source_teams` (
  `crawl_candidate_entity_id` bigint NOT NULL,
  `source_teams` varchar(255) DEFAULT NULL,
  KEY `fk_crawl_source_teams_candidate` (`crawl_candidate_entity_id`),
  CONSTRAINT `fk_crawl_source_teams_candidate` FOREIGN KEY (`crawl_candidate_entity_id`) REFERENCES `crawl_candidates` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `event_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `client_ip` varchar(64) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `keyword` varchar(255) DEFAULT NULL,
  `path` varchar(255) DEFAULT NULL,
  `place_id` bigint DEFAULT NULL,
  `referrer` varchar(64) DEFAULT NULL,
  `session_id` varchar(64) DEFAULT NULL,
  `team` varchar(64) DEFAULT NULL,
  `type` enum('CLICK_KAKAO','CLICK_NAVER','FILTER_TEAM','PAGE_VIEW','SEARCH','SHARE','SUBMIT_REPORT','VIEW_VENUE','WRITE_REVIEW') NOT NULL,
  `user_agent` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_event_type` (`type`),
  KEY `idx_event_created_at` (`created_at`),
  KEY `idx_event_place_id` (`place_id`),
  KEY `idx_event_session_id` (`session_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `game_schedule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `away_score` int DEFAULT NULL,
  `away_team` varchar(32) DEFAULT NULL,
  `away_team_code` varchar(8) DEFAULT NULL,
  `game_date` date DEFAULT NULL,
  `game_id` varchar(32) NOT NULL,
  `home_score` int DEFAULT NULL,
  `home_team` varchar(32) DEFAULT NULL,
  `home_team_code` varchar(8) DEFAULT NULL,
  `stadium` varchar(32) DEFAULT NULL,
  `start_time` datetime(6) DEFAULT NULL,
  `status` enum('CANCELED','FINISHED','LIVE','SCHEDULED') NOT NULL,
  `status_info` varchar(32) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_id` (`game_id`),
  KEY `idx_game_date` (`game_date`),
  KEY `idx_game_home_team` (`home_team`),
  KEY `idx_game_away_team` (`away_team`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `notices` (
  `id` bigint NOT NULL,
  `active` bit(1) NOT NULL,
  `content` varchar(500) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `places` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `address` varchar(255) DEFAULT NULL,
  `category` varchar(255) DEFAULT NULL,
  `category_group_code` varchar(255) DEFAULT NULL,
  `category_name` varchar(255) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `distance_meters` int NOT NULL,
  `district` varchar(255) DEFAULT NULL,
  `instagram_url` varchar(255) DEFAULT NULL,
  `kakao_place_id` varchar(255) DEFAULT NULL,
  `kakao_place_url` varchar(255) DEFAULT NULL,
  `latitude` double NOT NULL,
  `longitude` double NOT NULL,
  `name` varchar(255) DEFAULT NULL,
  `naver_map_url` varchar(255) DEFAULT NULL,
  `note` varchar(255) DEFAULT NULL,
  `phone` varchar(255) DEFAULT NULL,
  `rating` double NOT NULL,
  `representative_image_url` varchar(255) DEFAULT NULL,
  `review_count` int NOT NULL,
  `road_address` varchar(255) DEFAULT NULL,
  `status` varchar(255) DEFAULT NULL,
  `team` varchar(255) DEFAULT NULL,
  `team_id` bigint NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `place_entity_photos` (
  `place_entity_id` bigint NOT NULL,
  `photos` varchar(255) DEFAULT NULL,
  KEY `fk_place_photos_place` (`place_entity_id`),
  CONSTRAINT `fk_place_photos_place` FOREIGN KEY (`place_entity_id`) REFERENCES `places` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `place_entity_tags` (
  `place_entity_id` bigint NOT NULL,
  `tags` varchar(255) DEFAULT NULL,
  KEY `fk_place_tags_place` (`place_entity_id`),
  CONSTRAINT `fk_place_tags_place` FOREIGN KEY (`place_entity_id`) REFERENCES `places` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `reports` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `address` varchar(255) DEFAULT NULL,
  `content` varchar(255) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `place_name` varchar(255) DEFAULT NULL,
  `reference_link` varchar(255) DEFAULT NULL,
  `reject_reason` varchar(255) DEFAULT NULL,
  `status` varchar(255) DEFAULT NULL,
  `team` varchar(255) DEFAULT NULL,
  `team_id` bigint NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `reviews` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `active` bit(1) NOT NULL,
  `content` varchar(255) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `place_id` bigint NOT NULL,
  `rating` int NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
