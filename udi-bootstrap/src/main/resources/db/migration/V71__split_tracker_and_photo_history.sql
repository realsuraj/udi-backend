CREATE TABLE tnv_trackers.visits (
  serial_no INTEGER PRIMARY KEY,
  user_id VARCHAR(36) REFERENCES app_users(id),
  user_name VARCHAR(160) NOT NULL,
  city VARCHAR(120) NOT NULL,
  start_date DATE NOT NULL,
  end_date DATE NOT NULL CHECK (end_date >= start_date),
  status VARCHAR(20) NOT NULL,
  revision INTEGER NOT NULL DEFAULT 1,
  updated_by VARCHAR(36) NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at TIMESTAMP WITH TIME ZONE,
  deleted_by VARCHAR(36),
  store_manager_id VARCHAR(36),
  zone VARCHAR(16) CHECK (zone IN ('WEST01','SOUTH02','EAST03','NORTH04','REST OF WEST07','REST OF EAST10','REST OF SOUTH12','REST OF NORTH13','North','North East','East','South East','South','South West','West','North West')),
  purpose VARCHAR(500) NOT NULL,
  CHECK (status IN ('Planned','Completed','Cancelled')),
  CHECK ((deleted_at IS NULL) = (deleted_by IS NULL))
);
INSERT INTO tnv_trackers.visits
SELECT serial_no,asm_id AS user_id,asm_name AS user_name,city,start_date,end_date,status,revision,updated_by,updated_at,deleted_at,deleted_by,store_manager_id,zone,
       purpose
FROM tnv_trackers.activities WHERE tracker='travel';
CREATE INDEX visits_period ON tnv_trackers.visits(end_date,start_date);
CREATE INDEX visits_owner ON tnv_trackers.visits(user_id,end_date);

CREATE TABLE tnv_trackers.store_visibility (
  serial_no INTEGER PRIMARY KEY,
  user_id VARCHAR(36) REFERENCES app_users(id),
  user_name VARCHAR(160) NOT NULL,
  city VARCHAR(120) NOT NULL,
  start_date DATE NOT NULL,
  end_date DATE NOT NULL CHECK (end_date >= start_date),
  status VARCHAR(20) NOT NULL,
  revision INTEGER NOT NULL DEFAULT 1,
  updated_by VARCHAR(36) NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted_at TIMESTAMP WITH TIME ZONE,
  deleted_by VARCHAR(36),
  store_manager_id VARCHAR(36),
  zone VARCHAR(16) CHECK (zone IN ('WEST01','SOUTH02','EAST03','NORTH04','REST OF WEST07','REST OF EAST10','REST OF SOUTH12','REST OF NORTH13','North','North East','East','South East','South','South West','West','North West')),
  brand VARCHAR(120) NOT NULL REFERENCES tnv_trackers.brands(name) ON UPDATE CASCADE,
  store_name VARCHAR(160) NOT NULL,
  display_type VARCHAR(80) NOT NULL,
  outlet_location VARCHAR(240),
  allocated_by_name VARCHAR(160),
  channel VARCHAR(4) CHECK (channel IN ('MT','GT','Ecom')),
  FOREIGN KEY (store_name,city) REFERENCES tnv_trackers.stores(name,city),
  CHECK (status IN ('Planned','Live','Completed','Not executed')),
  CHECK ((deleted_at IS NULL) = (deleted_by IS NULL))
);
INSERT INTO tnv_trackers.store_visibility
SELECT serial_no,asm_id AS user_id,asm_name AS user_name,city,start_date,end_date,status,revision,updated_by,updated_at,deleted_at,deleted_by,store_manager_id,zone,
       brand,store_name,display_type,outlet_location,allocated_by_name,channel
FROM tnv_trackers.activities WHERE tracker='visibility';
CREATE INDEX store_visibility_period ON tnv_trackers.store_visibility(end_date,start_date);
CREATE INDEX store_visibility_owner ON tnv_trackers.store_visibility(user_id,end_date);

CREATE TABLE tnv_trackers.photo_policy (
  id INTEGER PRIMARY KEY CHECK (id=1),
  expiry_days INTEGER NOT NULL CHECK (expiry_days BETWEEN 1 AND 3650)
);
INSERT INTO tnv_trackers.photo_policy VALUES (1,30);

CREATE TABLE tnv_trackers.store_photo_history (
  id VARCHAR(36) PRIMARY KEY,
  display_serial INTEGER NOT NULL REFERENCES tnv_trackers.store_visibility(serial_no),
  store_name VARCHAR(160) NOT NULL,
  city VARCHAR(120) NOT NULL,
  uploaded_by VARCHAR(36) NOT NULL,
  uploaded_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  archived_at TIMESTAMP WITH TIME ZONE,
  position_no INTEGER NOT NULL DEFAULT 0,
  photo BYTEA NOT NULL,
  FOREIGN KEY (store_name,city) REFERENCES tnv_trackers.stores(name,city)
);
CREATE INDEX display_photo_current ON tnv_trackers.store_photo_history(display_serial,archived_at,uploaded_at);
CREATE INDEX store_photo_lookup ON tnv_trackers.store_photo_history(store_name,city,uploaded_at);
-- The last edit is the only historical timestamp available for legacy photos.
INSERT INTO tnv_trackers.store_photo_history(id,display_serial,store_name,city,uploaded_by,uploaded_at,photo)
SELECT CONCAT('legacy-',serial_no),serial_no,store_name,city,updated_by,updated_at,photo
FROM tnv_trackers.activities WHERE tracker='visibility' AND photo IS NOT NULL;
DROP TABLE tnv_trackers.activities;
