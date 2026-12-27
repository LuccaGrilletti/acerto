-- An offering that already had orders cannot leave a published menu (order_items points to it);
-- the admin closes its sales instead (ADR-0017). Its orders stay valid.
ALTER TABLE menu_offerings ADD COLUMN sales_closed BOOLEAN NOT NULL DEFAULT FALSE;
