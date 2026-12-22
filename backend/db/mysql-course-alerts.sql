USE tripit;

-- 코스 알림: "이 조건으로 코스가 생기면 알려줘". mysql-planned-features.sql(notifications 테이블)을 먼저 실행해야 한다.
-- 여러 번 실행해도 된다.

CREATE TABLE IF NOT EXISTS course_alerts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    conditions_json VARCHAR(2000) NOT NULL,
    region VARCHAR(30) NULL,
    summary VARCHAR(200) NOT NULL,
    expires_on DATE NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_course_alerts_waiting (active, expires_on, region),
    INDEX idx_course_alerts_member (member_id, created_at),
    FOREIGN KEY (member_id) REFERENCES members(id)
);

-- 알림을 보낸 기록. 같은 조건과 매물로는 한 번만 보낸다.
CREATE TABLE IF NOT EXISTS course_alert_hits (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    alert_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    notification_id BIGINT NOT NULL,
    check_ms INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    hidden_at DATETIME(6) NULL,
    UNIQUE KEY uk_course_alert_hits (alert_id, product_id),
    INDEX idx_course_alert_hits_notification (notification_id),
    FOREIGN KEY (alert_id) REFERENCES course_alerts(id) ON DELETE CASCADE,
    FOREIGN KEY (product_id) REFERENCES products(id),
    FOREIGN KEY (notification_id) REFERENCES notifications(id) ON DELETE CASCADE
);

-- 새 매물 하나를 기다리는 조건들과 맞춰 본 기록 (확인 시간 측정용)
CREATE TABLE IF NOT EXISTS course_alert_runs (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NOT NULL,
    alerts_checked INT NOT NULL,
    matched INT NOT NULL,
    elapsed_ms INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_course_alert_runs_created (created_at)
);
