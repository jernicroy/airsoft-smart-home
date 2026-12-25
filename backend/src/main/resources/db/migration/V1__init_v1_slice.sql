CREATE TABLE devices (
    id                          BIGSERIAL PRIMARY KEY,
    device_id                   VARCHAR(64)  NOT NULL UNIQUE,
    display_name                VARCHAR(120) NOT NULL,
    location                    VARCHAR(160),
    timezone                    VARCHAR(64)  NOT NULL DEFAULT 'Asia/Kolkata',
    token_hash                  VARCHAR(64)  NOT NULL,
    firmware_version            VARCHAR(32),
    hardware_version            VARCHAR(32),
    applied_config_version      INT          NOT NULL DEFAULT 0,
    desired_config_version      INT          NOT NULL DEFAULT 0,
    desired_enabled             BOOLEAN      NOT NULL DEFAULT FALSE,
    applied_enabled             BOOLEAN      NOT NULL DEFAULT FALSE,
    heartbeat_interval_seconds  INT          NOT NULL DEFAULT 60,
    last_seen_at                TIMESTAMP WITH TIME ZONE,
    uptime_seconds              BIGINT,
    last_ip                     VARCHAR(45),
    wifi_ssid                   VARCHAR(64),
    signal_strength             INT,
    rtc_available               BOOLEAN      NOT NULL DEFAULT FALSE,
    rtc_time_valid              BOOLEAN      NOT NULL DEFAULT FALSE,
    rtc_date_time               VARCHAR(32),
    valve_commanded_open        BOOLEAN      NOT NULL DEFAULT FALSE,
    watering_mode               VARCHAR(16)  NOT NULL DEFAULT 'NONE',
    active_schedule_id          INT,
    watering_duration_seconds   INT          NOT NULL DEFAULT 0,
    watering_elapsed_seconds    INT          NOT NULL DEFAULT 0,
    watering_remaining_seconds  INT          NOT NULL DEFAULT 0,
    created_at                  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at                  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE device_configs (
    id                             BIGSERIAL PRIMARY KEY,
    device_fk                      BIGINT       NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    config_version                 INT          NOT NULL,
    enabled                        BOOLEAN      NOT NULL,
    max_watering_duration_seconds  INT          NOT NULL,
    heartbeat_interval_seconds     INT          NOT NULL,
    raw_esp_json                   TEXT         NOT NULL,
    sync_status                    VARCHAR(24)  NOT NULL,
    sync_error                     VARCHAR(255),
    created_at                     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    applied_at                     TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_device_config_version UNIQUE (device_fk, config_version)
);

CREATE INDEX idx_device_configs_device_version
    ON device_configs (device_fk, config_version DESC);

CREATE TABLE watering_schedules (
    id                BIGSERIAL PRIMARY KEY,
    device_config_fk  BIGINT      NOT NULL REFERENCES device_configs(id) ON DELETE CASCADE,
    schedule_id       INT         NOT NULL,
    start_time        VARCHAR(5)  NOT NULL,
    duration_seconds  INT         NOT NULL,
    enabled           BOOLEAN     NOT NULL,
    CONSTRAINT uq_config_schedule_id UNIQUE (device_config_fk, schedule_id)
);

CREATE TABLE device_commands (
    id               BIGSERIAL PRIMARY KEY,
    command_id       UUID         NOT NULL UNIQUE,
    device_fk        BIGINT       NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    command_type     VARCHAR(24)  NOT NULL,
    payload_json     TEXT         NOT NULL,
    status           VARCHAR(24)  NOT NULL,
    idempotency_key  VARCHAR(128),
    expires_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    delivered_at     TIMESTAMP WITH TIME ZONE,
    acked_at         TIMESTAMP WITH TIME ZONE,
    result_message   VARCHAR(255),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_device_commands_poll
    ON device_commands (device_fk, status, expires_at);

ALTER TABLE device_commands
    ADD CONSTRAINT uq_device_commands_idempotency UNIQUE (device_fk, idempotency_key);
