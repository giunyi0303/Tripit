-- 받은 코스 알림 지우기. 알림(notifications)은 지우지 않고 코스 알림 기록에 숨긴 시각만 남긴다.
-- 그래서 "알림 N번 받음"과 LLM 지표 대시보드의 발송·열람 통계는 그대로다.
-- mysql-course-alerts.sql을 실행한 DB에서 한 번만 실행한다.
USE tripit;

ALTER TABLE course_alert_hits ADD COLUMN hidden_at DATETIME(6) NULL;
