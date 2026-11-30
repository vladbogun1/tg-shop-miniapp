-- Pictures of documents for the AI are now kept 90 days instead of 7 (AiFile.KEEP), and the pictures of a supply draft
-- that is not accepted yet are kept until it is accepted or deleted (SupplyDrafts holds them). The stored deletion dates
-- were set by the old rule: move them. Only later, never earlier. Data only: the old backend reads expires_at as before.

UPDATE ai_files
SET expires_at = GREATEST(expires_at, created_at + INTERVAL 90 DAY);

-- Files of open drafts (file_ids is a comma-separated list of ai_files ids): held, as SupplyDrafts.HELD_WHILE_OPEN does.
UPDATE ai_files f
    JOIN supply_drafts d ON FIND_IN_SET(f.id, d.file_ids) > 0
SET f.expires_at = GREATEST(f.expires_at, NOW(6) + INTERVAL 3650 DAY)
WHERE d.status <> 'ACCEPTED';
