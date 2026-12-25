-- Periods in which points were deleted by hand. The Android app keeps a copy of the history and
-- reads this list to drop them there too. No locations are kept, only the time span.
CREATE TABLE deleted_periods (
  id      INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  from_ts INTEGER NOT NULL,
  to_ts   INTEGER NOT NULL
);
CREATE INDEX deleted_periods_user ON deleted_periods(user_id, id);
