-- One row per day and kind of build. There is nothing in here about a person or a single launch.
CREATE TABLE launches (
  day TEXT NOT NULL,
  version TEXT NOT NULL,
  edition TEXT NOT NULL,
  client TEXT NOT NULL,
  count INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (day, version, edition, client)
) WITHOUT ROWID;
