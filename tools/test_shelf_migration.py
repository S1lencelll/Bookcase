"""After assembleDebug, exercise Room shelf migrations from v11, v12 and v13 to v16 in memory."""
import re
import sqlite3
from contextlib import closing
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LOCAL = Path("com/starreader/app/data/local")
source = ROOT / "app/src/main/java" / LOCAL
generated = ROOT / "app/build/generated/ksp/debug/java" / LOCAL / "AppDatabase_Impl.java"
ddl = re.findall(r'db.execSQL\("(CREATE TABLE IF NOT EXISTS [^"]+)"\)', generated.read_text("utf8"))
schema = {sql.split("`")[1]: sql for sql in ddl if "`" in sql}
assert "overviewReady" in schema["character_cards"], "Rebuild assembleDebug to generate the v16 Room schema"
database = (source / "AppDatabase.kt").read_text("utf8")
shelf = (source / "ShelfData.kt").read_text("utf8")
book = (source / "BookDao.kt").read_text("utf8")
comic = re.search(r'const val BOOK_IS_COMIC\s*=\s*"([^"]+)"', shelf)[1]
entity = (source / "BookEntity.kt").read_text("utf8")
constants = dict(re.findall(r'const val (SOURCE_\w+) = "(\w+)"', entity))
comic = re.sub(r'\$\{BookEntity\.(SOURCE_\w+)\}', lambda m: constants[m[1]], comic)
literal = r'(?:"""(.*?)"""|"([^"]+)")'


def queries(kotlin):
    pattern = r'@Query\(\s*' + literal + r'\s*\)\s*(?:suspend\s+)?fun\s+(\w+)\('
    return {name: (multi or single).replace("$BOOK_IS_COMIC", comic)
            for multi, single, name in re.findall(pattern, kotlin, re.S)}


def migrate(db, version):
    marker = f"object : Migration({version}, {version + 1})"
    assert f"MIGRATION_{version}_{version + 1}" in database.split(".addMigrations(")[1].split(")")[0]
    block = database.split(marker)[1].split("object : Migration(")[0].split("fun get(")[0]
    statements = re.findall(r'db\.execSQL\(\s*' + literal + r'\s*\)', block, re.S)
    assert len(statements) == block.count("db.execSQL") > 0, marker
    with db:
        for multi, single in statements:
            db.execute((multi or single).replace("$BOOK_IS_COMIC", comic))


def columns(db, table):
    return db.execute(f"PRAGMA table_info({table})").fetchall()


def setup(db, version):
    db.execute("PRAGMA foreign_keys = ON")
    for table, sql in schema.items():
        if version < 16 and table == "character_cards":
            sql = sql.replace(", `overviewReady` INTEGER NOT NULL DEFAULT 0", "")
        if version < 15 and table in ("story_links", "story_clues"):
            continue
        if version < 14:
            if table in ("character_events", "character_progress"):
                continue
            if table == "ai_messages":
                sql = sql.replace(", `readingJson` TEXT, `starred` INTEGER NOT NULL DEFAULT 0", "")
            if table == "character_cards":
                sql = sql.split(", `importance`")[0] + ")"
        if version == 11:
            if table in ("browsing_history", "shelf_groups"):
                continue
            if table == "books":
                sql = sql.split(", `markedFinished`")[0] + ")"
        elif version == 12 and table == "shelf_groups":
            sql = "CREATE TABLE shelf_groups (name TEXT NOT NULL PRIMARY KEY)"
        db.execute(sql)


def populate(db, table, **values):
    row = [values.get(name, "fixture" if typ == "TEXT" else 1)
           for _, name, typ, *_ in columns(db, table)]
    db.execute(f"INSERT INTO {table} VALUES ({','.join('?' * len(row))})", row)


def snapshot(db, version=13):
    # Match the entire book row except for the one field a group operation may change.
    fields = [name for _, name, *_ in columns(db, "books") if name != "groupName"]
    data = {"books": db.execute(f"SELECT {','.join(fields)} FROM books ORDER BY id").fetchall()}
    for table in ("chapters", "bookmarks", "reading_stats", "highlight_notes", "browsing_history"):
        if version == 11 and table == "browsing_history":
            data[table] = []
            continue
        data[table] = db.execute(f"SELECT * FROM {table} ORDER BY rowid").fetchall()
    return data


def memberships(db):
    return dict(db.execute("SELECT id, groupName FROM books"))


def groups(db):
    return {(name, kind): pinned for name, kind, pinned in db.execute(
        "SELECT name, isComic, isPinned FROM shelf_groups"
    )}


shelf_sql, book_sql = queries(shelf), queries(book)


def regroup(db, old, name, is_comic):
    args = dict(old=old, name=name, isComic=is_comic)
    with db:
        if name:
            # Mirror the repository's create(old.copy(name = name)) before moving members.
            _, _, pinned = db.execute(shelf_sql["findGroup"], dict(name=old, isComic=is_comic)).fetchone()
            db.execute("INSERT INTO shelf_groups(name,isComic,isPinned) VALUES (?,?,?)",
                       (name, is_comic, pinned))
        db.execute(shelf_sql["regroup"], args)
        db.execute(shelf_sql["removeGroup"], args)


def run_batch(db, method, ids, is_comic, **args):
    keys = {f"id{i}": value for i, value in enumerate(ids)}
    sql = book_sql[method].replace(":bookIds", ",".join(":" + key for key in keys))
    return db.execute(sql, dict(keys, isComic=is_comic, **args))


def verify_upgrade(db, version):
    setup(db, version)
    populate(db, "books", id=1, sourceType="WEB_NOVEL", groupName="日轻", progressPercent=.625,
             lastReadChapterIndex=10, lastReadOffset=789, chapterCount=18,
             markedFinished=0, unreadFrom=-1)
    populate(db, "books", id=2, sourceType="LOCAL_TXT", groupName="", progressPercent=.25)
    populate(db, "chapters", bookId=1, chapterIndex=10, cachedContent="保留正文")
    populate(db, "bookmarks", bookId=1, chapterIndex=10, charOffset=789)
    populate(db, "reading_stats")
    populate(db, "highlight_notes", bookId=1, chapterIndex=10, quoteText="保留划线")
    if version == 11:
        before = snapshot(db, 11)
        before["books"] = [row + (0, -1, "") for row in before["books"]]
        migrate(db, 11)
        assert snapshot(db) == before
        assert memberships(db) == {1: "日轻", 2: ""}
        assert db.execute("SELECT * FROM shelf_groups").fetchall() == [("日轻",)]
    elif version == 13:
        db.executemany("INSERT INTO shelf_groups(name,isComic,isPinned) VALUES (?,?,?)",
                       [("日轻", 0, 1), ("空组", 1, 1)])
    else:
        db.executemany("INSERT INTO shelf_groups(name) VALUES (?)",
                       [("日轻",), ("连载",), ("漫画",), ("空组",)])
        for index, (kind, name) in enumerate([
            ("WEB_NOVEL", "连载"), ("LOCAL_EPUB", "连载"),
            ("LOCAL_COMIC", "连载"), ("WEB_COMIC", "连载"),
            ("WEB_COMIC", "漫画"), ("LOCAL_TXT", "缺记录"), ("WEB_COMIC", "缺记录漫"),
        ], start=3):
            populate(db, "books", id=index, sourceType=kind, groupName=name,
                     lastReadChapterIndex=index, lastReadOffset=index * 23,
                     lastReadTimestamp=index * 1000, progressPercent=index / 10,
                     chapterCount=40, markedFinished=index % 2, unreadFrom=15,
                     latestTitle="更新一话", isPinned=index % 2)
        populate(db, "chapters", bookId=6, chapterIndex=6, imagePathsJson='["page.jpg"]')
        populate(db, "browsing_history", entryKey="历史", chapter=7)
    data = snapshot(db)
    expected = memberships(db)
    if version < 13:
        migrate(db, 12)
    migrate(db, 13)
    migrate(db, 14)
    migrate(db, 15)
    with closing(sqlite3.connect(":memory:")) as current:
        setup(current, 16)
        tables = "SELECT name FROM sqlite_master WHERE type='table' ORDER BY name"
        assert db.execute(tables).fetchall() == current.execute(tables).fetchall()
        for table in schema:
            # Room compares column definitions by name, not migration order.
            assert sorted(row[1:] for row in columns(db, table)) == sorted(
                row[1:] for row in columns(current, table)), table
    assert snapshot(db) == data
    assert memberships(db) == expected
    wanted = {("日轻", 0): int(version == 13)}
    if version == 13:
        wanted["空组", 1] = 1
    if version == 12:
        wanted.update({("连载", 0): 0, ("连载", 1): 0, ("漫画", 1): 0,
                       ("空组", 0): 0, ("空组", 1): 0, ("缺记录", 0): 0, ("缺记录漫", 1): 0})
    assert groups(db) == wanted

    for prior, target in [("日轻", "轻小说"), ("轻小说", "")]:
        regroup(db, prior, target, 0)
        expected[1] = target
        pinned = wanted.pop((prior, 0))
        if target:
            wanted[target, 0] = pinned
        assert groups(db) == wanted
        assert memberships(db) == expected
        assert snapshot(db) == data
    if version == 12:
        verify_group_actions(db, expected, wanted)
        assert snapshot(db) == data

    for index in range(110):
        populate(db, "browsing_history", entryKey=str(index), visited=index)
    db.execute(shelf_sql["trim"])
    assert db.execute("SELECT COUNT(*), MIN(visited), MAX(visited) FROM browsing_history").fetchone() == (100, 10, 109)
    for n in (20, 22):
        db.execute(book_sql["appended"], dict(count=n, time=2, title="更新", id=1))
    for i, expected_unread in [(15, 18), (19, 20), (21, -1), (0, -1)]:
        db.execute(book_sql["updateProgress"], dict(bookId=1, chapterIndex=i, charOffset=0, percent=.5, timestamp=3))
        assert db.execute("SELECT unreadFrom FROM books WHERE id=1").fetchone()[0] == expected_unread
    assert not db.execute("PRAGMA foreign_key_check").fetchall()
    assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)


def verify_group_actions(db, expected, wanted):
    # The comic version of 连载 can be pinned, renamed and dissolved independently.
    db.execute(shelf_sql["setGroupPinned"], dict(name="连载", isComic=1, pinned=1))
    wanted["连载", 1] = 1
    # A restored legacy backup may lack the metadata row for an existing group.
    db.execute(shelf_sql["removeGroup"], dict(old="缺记录", isComic=0))
    db.execute(shelf_sql["fillMissingGroups"])
    assert db.execute(shelf_sql["groups"]).fetchone() == ("连载", 1, 1)
    assert groups(db) == wanted
    regroup(db, "连载", "追更", 1)
    wanted["追更", 1] = wanted.pop(("连载", 1))
    expected[5] = expected[6] = "追更"
    assert groups(db) == wanted
    assert memberships(db) == expected
    regroup(db, "追更", "", 1)
    del wanted["追更", 1]
    expected[5] = expected[6] = ""
    assert groups(db) == wanted
    assert memberships(db) == expected

    # A stale mixed selection must not move books across media types. Undo must
    # leave a book alone if it has already been moved to another group again.
    ids = [3, 4, 5, 6]
    assert dict(run_batch(db, "groupMembership", ids, 1)) == {5: "", 6: ""}
    run_batch(db, "setGroupBatch", ids, 1, groupName="空组")
    expected[5] = expected[6] = "空组"
    assert memberships(db) == expected
    db.execute(shelf_sql["removeEmptyGroup"], dict(isComic=1, name="空组"))
    assert groups(db) == wanted
    run_batch(db, "setGroupBatch", [6], 1, groupName="漫画")
    run_batch(db, "restoreGroupBatch", ids, 1, groupName="", target="空组")
    expected[5], expected[6] = "", "漫画"
    assert memberships(db) == expected
    db.execute(shelf_sql["setGroupPinned"], dict(name="空组", isComic=1, pinned=1))
    db.execute(shelf_sql["removeEmptyGroup"], dict(isComic=1, name="空组"))
    assert groups(db)["空组", 1] == 1
    db.execute(shelf_sql["setGroupPinned"], dict(name="空组", isComic=1, pinned=0))
    db.execute(shelf_sql["removeEmptyGroup"], dict(isComic=1, name="空组"))
    del wanted["空组", 1]
    assert groups(db) == wanted


def verify_smart_shelf(db):
    setup(db, 14)
    chapters = queries((source / "ChapterDao.kt").read_text("utf8"))
    for book_id, kind in enumerate(["WEB_NOVEL", "WEB_COMIC", "WEB_COMIC", "WEB_NOVEL", "LOCAL_TXT"], 1):
        populate(db, "books", id=book_id, sourceType=kind, groupName="旧分组",
                 lastReadChapterIndex=2, lastReadOffset=11, progressPercent=.375)
        populate(db, "chapters", bookId=book_id, chapterIndex=2, title="第 3 章",
                 cachedContent="正文" if book_id in (1, 5) else "",
                 imagePathsJson='["page"]' if book_id in (2, 3) else "[]",
                 downloadStatus=1 if book_id in (2, 4) else 0)
    before = snapshot(db)
    assert db.execute(chapters["observeOfflineBooks"]).fetchall() == [(1,), (2,)]
    assert db.execute(chapters["readingTitle"], dict(bookId=1, chapterIndex=2)).fetchone() == ("第 3 章",)
    assert db.execute(chapters["lastIndex"], dict(bookId=2)).fetchone() == (2,)
    assert snapshot(db) == before
    db.execute("UPDATE chapters SET cachedContent=NULL, downloadStatus=0")
    assert not db.execute(chapters["observeOfflineBooks"]).fetchall()


def verify_large_move(db):
    setup(db, 12)
    # More books than the bind parameter limit on older Android SQLite builds.
    if hasattr(db, "setlimit"):
        db.setlimit(sqlite3.SQLITE_LIMIT_VARIABLE_NUMBER, 999)
    ids = list(range(1, 1251))
    for i in ids:
        populate(db, "books", id=i, sourceType="LOCAL_TXT" if i % 7 else "WEB_COMIC",
                 groupName="S1's 收藏" if i % 3 else "", lastReadOffset=i, progressPercent=.375)
    before = snapshot(db)
    initial = memberships(db)
    migrate(db, 12)
    migrate(db, 13)
    db.execute("INSERT INTO shelf_groups(name,isComic) VALUES (?,0)", ("新分组",))

    def execute(method, subset, **args):
        for start in range(0, len(subset), 500):
            run_batch(db, method, subset[start:start + 500], 0, **args)

    execute("setGroupBatch", ids, groupName="新分组")
    assert memberships(db) == {i: "新分组" if i % 7 else original for i, original in initial.items()}
    for old in set(initial.values()):
        execute("restoreGroupBatch", [i for i in ids if initial[i] == old], groupName=old, target="新分组")
    assert memberships(db) == initial and snapshot(db) == before
    assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)


for start in (11, 12, 13):
    with closing(sqlite3.connect(":memory:")) as connection:
        verify_upgrade(connection, start)
with closing(sqlite3.connect(":memory:")) as connection:
    verify_large_move(connection)
with closing(sqlite3.connect(":memory:")) as connection:
    verify_smart_shelf(connection)
print("PASS: Room 11/12/13 -> 16, scoped shelf groups, pin/rename/dissolve, move/undo, "
      "reading progress, cached content, bookmarks, stats, notes, history cap, unread transitions, "
      "1250-book batch move/undo, offline index and current chapter queries")
