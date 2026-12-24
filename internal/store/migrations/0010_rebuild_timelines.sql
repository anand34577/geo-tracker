-- Stays used to run on through any silence, so months without data became one months-long visit.
-- They now end after 48 quiet hours; rebuild every timeline once to correct the stored ones.
UPDATE users SET timeline_dirty_from = 0;
