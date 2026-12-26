"""Exercise the actual Room 16->17 statements against a library with gaps, not just a mock DAO."""
from pathlib import Path
import re
import sqlite3

base = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/starreader/app/data/local'
src = (base / 'AppDatabase.kt').read_text(encoding='utf-8')
queries = (base / 'ChapterDao.kt').read_text(encoding='utf-8')
conn = sqlite3.connect(":memory:")
conn.executescript("""
PRAGMA foreign_keys=ON;
CREATE TABLE books(id INTEGER PRIMARY KEY,lastReadChapterIndex INTEGER,lastReadOffset INTEGER,groupName TEXT);
CREATE TABLE chapters(bookId INTEGER,chapterIndex INTEGER,chapterUrl TEXT,href TEXT,startOffset INTEGER,
  PRIMARY KEY(bookId,chapterIndex));
INSERT INTO books VALUES(1,9,912,'读到一半'),(2,2,3,'漫画'),(3,0,0,'本地');
""")
for book in (1,2,3):
    conn.executemany("INSERT INTO chapters VALUES(?,?,?,?,?)",
        ((book,c,f"https://example.org/{c}" if book==1 else None, f"{c}.html" if book==2 else None,c*10) for c in range(12)))
migration = src.split("val MIGRATION_16_17 =",1)[1].split("\n        }",1)[0]
conn.execute(migration.split('"""')[1])
key = queries.split('const val VISIT_KEY = """')[1].split('"""')[0]
def sql(part):
    return part.replace('""" + VISIT_KEY + """',key).replace('" + VISIT_KEY +\n        "',key).replace('"""','').strip('"')

get = sql(queries.split('const val VISITED = ')[1].split('\n\n')[0])
mark = sql(queries.split('@Query("INSERT OR IGNORE')[1].split('")\n')[0])
mark = 'INSERT OR IGNORE' + mark
mark_url = queries.split('@Query("""INSERT OR IGNORE')[1].split('""")')[0]
def seen(book):
    return [x for (x,) in conn.execute(get, {'bookId': book})]

assert seen(1) == []  # An old saved position is not a record of all earlier visits.
assert conn.execute("SELECT * FROM books WHERE id=1").fetchone() == (1,9,912,'读到一半')
for book in (1,2,3):
    for index in (0,9,9,0):
        conn.execute(mark, {'bookId':book, 'indices':index})
    assert seen(book) == [0,9]
    conn.execute(mark, {'bookId':book, 'indices':4})
    assert seen(book) == [0,4,9]
conn.execute("UPDATE chapters SET chapterIndex=chapterIndex+100 WHERE bookId=1")
conn.execute('INSERT OR IGNORE' + mark_url, {'bookId':1,'url':'https://example.org/2'})
assert seen(1) == [100,102,104,109]
conn.execute("UPDATE chapters SET chapterUrl='https://different.site/' WHERE bookId=1")
assert seen(1) == []
conn.execute("DELETE FROM books WHERE id=2")
assert conn.execute("SELECT count(*) FROM chapter_visits WHERE bookId=2").fetchone()[0] == 0
assert seen(3) == [0,4,9]
assert conn.execute("PRAGMA foreign_key_check").fetchall() == []
print('PASS: visits, 1->10->5, retries, reindex, new source, migration, progress, cascade')
