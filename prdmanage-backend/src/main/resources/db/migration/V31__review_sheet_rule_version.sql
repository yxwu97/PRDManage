-- Before rule 2 all published revisions used rule 1. Preserve the original calculation on each sheet.
ALTER TABLE t_review_sheet ADD COLUMN rule_version VARCHAR(64) NOT NULL DEFAULT '1' AFTER revision;
