-- Accusé de réception d'une alerte et relance unique (F-SEN-10).
alter table signaltrack.sentinel_event add column acked_at timestamptz, add column relaunched_at timestamptz;
