"""Exercise the real Room migration with legacy messages and a pre-upgrade character card."""
from pathlib import Path
import re
import sqlite3

root = Path(__file__).resolve().parents[1]
path = root / "app/src/main/java/com/starreader/app/data/local/AppDatabase.kt"
source = path.read_text("utf8")
upgrade = source.split("val MIGRATION_13_14 =", 1)[1].split("\n        }", 1)[0]
commands = re.findall(r'db.execSQL\((?:"""(.*?)"""|"([^"]+)")\)', upgrade, re.S)
db = sqlite3.connect(":memory:")
db.executescript("""
    PRAGMA foreign_keys = ON;
    CREATE TABLE books (id INTEGER PRIMARY KEY);
    INSERT INTO books VALUES (2);
    CREATE TABLE ai_messages (id INTEGER PRIMARY KEY, sessionId INTEGER, content TEXT);
    CREATE TABLE character_cards (id INTEGER PRIMARY KEY, bookId INTEGER, name TEXT, summary TEXT, lastUpdatedChapterIndex INTEGER);
    INSERT INTO ai_messages VALUES (11,1,'原始提问');
    INSERT INTO character_cards VALUES (22,2,'江澜','最初的记录',19);
    INSERT INTO character_cards VALUES (23,2,'同伴','',19);
""")
with db:
    for multi, single in commands:
        db.execute(multi or single)
assert db.execute("SELECT content, readingJson, starred FROM ai_messages").fetchone() == ('原始提问',None,0)
assert db.execute("SELECT cardId, chapterIndex, startOffset, detail FROM character_events").fetchall() == [(22,19,-1,'最初的记录')]
assert db.execute("SELECT count(*) FROM character_progress").fetchone() == (0,)
assert db.execute("SELECT summary, importance, appearances, roleOverride FROM character_cards WHERE id=22").fetchone() == ('最初的记录',0,0,0)
db.execute("INSERT INTO character_progress VALUES(2,20,'继续',520,0)")
story = source.split("val MIGRATION_14_15 =",1)[1].split("\n        }",1)[0]
with db:
    for multi, single in re.findall(r'db.execSQL\((?:"""(.*?)"""|"([^"]+)")\)', story, re.S):
        db.execute(multi or single)
assert db.execute("SELECT * FROM character_progress").fetchone() == (2,20,'继续',520,0)
assert db.execute("SELECT detail FROM character_events").fetchone() == ("最初的记录",)
db.execute("INSERT INTO story_links VALUES(1,22,23,19,0,520,'伙伴','一起出发')")
db.execute("INSERT INTO story_clues VALUES(1,2,19,0,'疑点','路标','谜面','原文',-1,-1,'','',0,-1)")
before = {name: db.execute("SELECT * FROM "+name).fetchall() for name in
          ("character_events", "character_progress", "story_links", "story_clues", "ai_messages")}
overview = source.split("val MIGRATION_15_16 =",1)[1].split("\n        }",1)[0]
with db:
    db.execute(re.search(r'db.execSQL\("([^"]+)"\)', overview)[1])
assert db.execute("SELECT summary,overviewReady FROM character_cards WHERE id=22").fetchone() == ('最初的记录',0)
for name, rows in before.items():
    assert db.execute("SELECT * FROM "+name).fetchall() == rows
db.execute("DELETE FROM character_cards WHERE id=22")
assert db.execute("SELECT count(*) FROM character_events").fetchone() == (0,)
assert db.execute("SELECT count(*) FROM story_links").fetchone() == (0,)
db.execute("DELETE FROM books WHERE id=2")
assert db.execute("SELECT count(*) FROM story_clues").fetchone() == (0,)
assert db.execute("PRAGMA foreign_key_check").fetchall() == []
assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)
db.close()
print("PASS: Room 13 -> 14 -> 15 -> 16, messages, timeline, partial progress and cascading links/clues")
