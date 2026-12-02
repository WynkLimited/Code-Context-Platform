ALTER TABLE snapshot_pull_requests
  ADD COLUMN merge_result_commit text CHECK (merge_result_commit IS NULL OR merge_result_commit ~ '^[0-9a-f]{40}$');
