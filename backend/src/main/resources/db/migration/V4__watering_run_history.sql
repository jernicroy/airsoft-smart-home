ALTER TABLE devices ADD COLUMN run_log_storage_healthy BOOLEAN;
ALTER TABLE devices ADD COLUMN run_log_dropped BIGINT;

CREATE TABLE watering_runs (
    id                BIGSERIAL PRIMARY KEY,
    device_fk         BIGINT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    run_id            VARCHAR(32) NOT NULL,
    mode              VARCHAR(12) NOT NULL,
    schedule_id       INT,
    config_version    INT NOT NULL,
    opened_at         TIMESTAMP,
    closed_at         TIMESTAMP,
    timezone          VARCHAR(64) NOT NULL,
    planned_seconds   INT NOT NULL,
    elapsed_millis    BIGINT,
    end_reason        VARCHAR(20) NOT NULL,
    received_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_watering_run_device_id UNIQUE (device_fk, run_id)
);

CREATE INDEX idx_watering_runs_device_cursor ON watering_runs (device_fk, id DESC);
