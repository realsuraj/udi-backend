ALTER TABLE tnv_trackers.activities DROP CONSTRAINT field_brand;
ALTER TABLE tnv_trackers.activities
  ADD CONSTRAINT field_brand
  FOREIGN KEY (brand) REFERENCES tnv_trackers.brands(name) ON UPDATE CASCADE;
