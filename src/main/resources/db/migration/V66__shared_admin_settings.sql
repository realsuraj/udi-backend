-- Keep administration settings with shared accounts and audit events.
DO $$
DECLARE
  identity_schema text := current_schema();
  table_name text;
BEGIN
  FOREACH table_name IN ARRAY ARRAY[
    'inventory_update_policy', 'notification_settings', 'notification_sender',
    'notification_sales_periods', 'notification_low_stock'
  ] LOOP
    EXECUTE format('ALTER TABLE pick_and_mix.%I SET SCHEMA %I', table_name, identity_schema);
  END LOOP;
END
$$;
