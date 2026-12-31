CREATE TABLE tnv_trackers.upload_receipts (
  owner_id VARCHAR(36) NOT NULL,
  tracker VARCHAR(12) NOT NULL,
  operation_id VARCHAR(36) NOT NULL,
  serial_no INTEGER NOT NULL,
  PRIMARY KEY (owner_id, tracker, operation_id)
);
