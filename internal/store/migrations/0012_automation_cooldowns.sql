-- The pause between runs counts arriving and leaving separately, so each event needs its own
-- "last fired" time: with a single one, arrive/leave/arrive at the edge of a place ran every time.
ALTER TABLE automations ADD COLUMN last_arrive_at INTEGER NOT NULL DEFAULT 0;
ALTER TABLE automations ADD COLUMN last_leave_at INTEGER NOT NULL DEFAULT 0;
UPDATE automations SET last_arrive_at = last_fired_at WHERE last_event = 'arrive' AND last_fired_at IS NOT NULL;
UPDATE automations SET last_leave_at = last_fired_at WHERE last_event = 'leave' AND last_fired_at IS NOT NULL;
