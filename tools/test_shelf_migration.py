"""Run after assembleDebug. Validate migration SQL against Room-generated tables in memory."""
import re
import sqlite3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LOCAL = Path("com/starreader/app/data/local")
source = ROOT / "app/src/main/java" / LOCAL
generated = ROOT / "app/build/generated/ksp/debug/java" / LOCAL / "AppDatabase_Impl.java"
ddl = re.findall(r'db.execSQL\("(CREATE TABLE IF NOT EXISTS [^"]+)"\)', generated.read_text("utf8"))
schema = {sql.split("`")[1]: sql for sql in ddl if chr(96) in sql}
migration = (source / "AppDatabase.kt").read_text("utf8").split("object : Migration(11, 12)")[1].split("fun get(")[0]
current = sqlite3.connect(":memory:")
old = sqlite3.connect(":memory:")
for table, sql in schema.items():
    current.execute(sql)
    if table in ("browsing_history", "shelf_groups"):
        continue
    if table == "books":
        sql = sql.split(", `markedFinished`")[0] + ")"
    old.execute(sql)


def columns(db, table):
    return db.execute(f"PRAGMA table_info({table})").fetchall()


def populate(table, **values):
    row = [values.get(name, "fixture" if typ == "TEXT" else 1)
           for _, name, typ, *_ in columns(old, table)]
    old.execute(f"INSERT INTO {table} VALUES ({','.join('?' * len(row))})", row)


populate("books", id=1, groupName="日轻", progressPercent=.625, lastReadOffset=789, chapterCount=18)
populate("books", id=2, groupName="", progressPercent=.25)
populate("chapters", bookId=1, chapterIndex=0, cachedContent="保留正文")
populate("bookmarks", bookId=1)
populate("reading_stats")
before = {name: old.execute(f"SELECT * FROM {name}").fetchall()
          for name in ("books", "chapters", "bookmarks", "reading_stats")}
with old:
    for sql in re.findall(r'db.execSQL\("([^"]+)"\)', migration):
        old.execute(sql)
for table in schema:
    assert columns(old, table) == columns(current, table), table
for table, data in before.items():
    assert [row[:len(data[0])] for row in old.execute(f"SELECT * FROM {table}")] == data
assert old.execute("SELECT name FROM shelf_groups").fetchall() == [("日轻",)]
assert old.execute("SELECT markedFinished,unreadFrom,latestTitle FROM books").fetchall() == [(0, -1, "")] * 2
dao = (source / "ShelfData.kt").read_text("utf8")
regroup = re.search(r'@Query\("(UPDATE books SET groupName [^"]+)"', dao)[1]
remove = re.search(r'@Query\("(DELETE FROM shelf_groups [^"]+)"', dao)[1]
for prior, target in [("日轻", "轻小说"), ("轻小说", "")]:
    with old:
        if target:
            old.execute("INSERT INTO shelf_groups VALUES (?)", (target,))
        old.execute(regroup, dict(old=prior, name=target))
        old.execute(remove, dict(old=prior))
    assert old.execute("SELECT groupName, lastReadOffset, progressPercent FROM books WHERE id=1").fetchone() == (target, 789, .625)
    assert old.execute("SELECT COUNT(*) FROM books").fetchone()[0] == 2
assert old.execute("SELECT COUNT(*) FROM shelf_groups").fetchone()[0] == 0
for index in range(110):
    populate("browsing_history", entryKey=str(index), visited=index)
old.execute(re.search(r'@Query\("(DELETE FROM browsing_history WHERE rowid [^"]+)"', dao)[1])
assert old.execute("SELECT COUNT(*), MIN(visited), MAX(visited) FROM browsing_history").fetchone() == (100, 10, 109)
book = (source / "BookDao.kt").read_text("utf8")
append = re.search(r'@Query\("(UPDATE books SET lastUpdateCheckTime [^"]*unreadFrom[^"]+)"', book)[1]
progress = re.search(r'"""\s*(UPDATE books SET\s+lastReadChapterIndex[^"]+)"', book)[1]
for n in (20, 22):
    old.execute(append, dict(count=n, time=2, title="更新", id=1))
for i, expected in [(15,18), (19,20), (21,-1), (0,-1)]:
    old.execute(progress, dict(bookId=1, chapterIndex=i, charOffset=0, percent=.5, timestamp=3))
    assert old.execute("SELECT unreadFrom FROM books WHERE id=1").fetchone()[0] == expected
assert not old.execute("PRAGMA foreign_key_check").fetchall()
assert old.execute("PRAGMA integrity_check").fetchone() == ("ok",)
print("PASS: Room 11->12 SQL, preserved books/chapters/bookmarks/stats, history cap and unread transitions")
