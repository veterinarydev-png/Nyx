-- Keep exactly one owner per group and align the owner membership with groups.owner_id.
UPDATE group_members
SET role='member'
WHERE role='owner';

UPDATE group_members
SET role='owner'
WHERE EXISTS (
  SELECT 1 FROM groups g
  WHERE g.id=group_members.group_id AND g.owner_id=group_members.user_id
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_group_one_owner
ON group_members(group_id)
WHERE role='owner';
