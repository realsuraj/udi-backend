ALTER SCHEMA operations RENAME TO pick_and_mix;
ALTER SCHEMA field_ops RENAME TO tnv_trackers;

-- PostgreSQL retains relation references but also retains literal function settings and bodies.
ALTER FUNCTION pick_and_mix.record_kiosk_stock_balance() SET search_path TO pick_and_mix, pg_catalog;
ALTER FUNCTION pick_and_mix.record_kiosk_daily_stock() SET search_path TO pick_and_mix, pg_catalog;

CREATE OR REPLACE FUNCTION pick_and_mix.close_punch_breaks() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
  cutoff TIMESTAMPTZ;
BEGIN
  cutoff := LEAST(NEW.checked_out_at, NEW.deleted_at, NEW.checked_in_at + interval '24 hours')
    AT TIME ZONE 'UTC';
  UPDATE pick_and_mix.promoter_breaks
  SET ended_at = GREATEST(started_at, cutoff)
  WHERE presence_report_id = NEW.id AND (ended_at IS NULL OR ended_at > cutoff);
  RETURN NEW;
END;
$$;
