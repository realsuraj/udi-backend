ALTER TABLE tnv_trackers.photo_policy ADD COLUMN frequency VARCHAR(10) NOT NULL DEFAULT 'CUSTOM'
  CHECK (frequency IN ('CUSTOM','DAILY','WEEKLY','MONTHLY'));
ALTER TABLE tnv_trackers.photo_policy ADD COLUMN weekday INTEGER NOT NULL DEFAULT 1 CHECK (weekday BETWEEN 1 AND 7);
ALTER TABLE tnv_trackers.photo_policy ADD COLUMN month_day INTEGER NOT NULL DEFAULT 1 CHECK (month_day BETWEEN 1 AND 31);
