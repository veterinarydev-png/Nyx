#!/usr/bin/env python3
"""Apply the exact D1 migration chain to a fresh SQLite database and check invariants."""
from pathlib import Path
import sqlite3

ROOT = Path(__file__).resolve().parents[1]
MIGRATIONS = sorted((ROOT / "migrations").glob("*.sql"))
if not MIGRATIONS:
    raise SystemExit("No migrations found")

db = sqlite3.connect(":memory:")
db.execute("PRAGMA foreign_keys = ON")
for migration in MIGRATIONS:
    db.executescript(migration.read_text(encoding="utf-8"))

# Smoke-test the key role, group, report-evidence and ownership constraints.
now = 1_800_000_000_000
users = [
    ("u1", "owner", "Owner", "s", "h", now),
    ("u2", "member", "Member", "s", "h", now),
    ("u3", "moderator", "Moderator", "s", "h", now),
]
db.executemany(
    "INSERT INTO users(id,username,display_name,pass_salt,pass_hash,created_at) VALUES(?,?,?,?,?,?)",
    users,
)
db.execute("UPDATE users SET role='super_admin' WHERE id='u1'")
db.execute(
    "INSERT INTO groups(id,name,owner_id,created_at,updated_at) VALUES('g1','Test','u1',?,?)",
    (now, now),
)
db.execute(
    "INSERT INTO group_members(group_id,user_id,role,added_by,joined_at) VALUES('g1','u1','owner','u1',?)",
    (now,),
)
db.execute(
    "INSERT INTO group_members(group_id,user_id,role,added_by,joined_at) VALUES('g1','u2','member','u1',?)",
    (now,),
)
try:
    db.execute(
        "INSERT INTO group_members(group_id,user_id,role,added_by,joined_at) VALUES('g1','u2','owner','u1',?)",
        (now,),
    )
except sqlite3.IntegrityError:
    pass
else:
    raise SystemExit("Owner uniqueness constraint was not enforced")

db.execute(
    "INSERT INTO reports(id,reporter_id,group_id,reason,created_at,evidence_kind,evidence_body,evidence_sender_username,evidence_captured_at) "
    "VALUES('r1','u2','g1','abuse',?,'group_message','evidence','member',?)",
    (now, now),
)
# The application's delete flow detaches report history before deleting a group.
db.execute("UPDATE reports SET group_id=NULL,group_message_id=NULL WHERE group_id='g1'")
db.execute("DELETE FROM groups WHERE id='g1'")
report = db.execute("SELECT evidence_body,group_id FROM reports WHERE id='r1'").fetchone()
assert report == ("evidence", None), report

print(f"OK: {len(MIGRATIONS)} migrations applied; ownership and report-evidence invariants passed.")
