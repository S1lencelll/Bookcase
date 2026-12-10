package com.starreader.app.data.repo

/**
 * 星阅内置精选书源（均已实测连通、免代理直连、支持分类书单与目录正文解析）。
 * 首次进入「发现」页且无书源时自动注入；也可在「书源管理 → 内置书源」随时一键恢复。
 */
object BuiltInLegadoSources {

    val JSON: String = """
[
  {
    "bookSourceName": "全本小说网（内置）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://www.quanben.io",
    "enabled": true,
    "customOrder": 0,
    "searchUrl": "https://www.quanben.io/index.php?c=book&a=search&keywords={{key}}",
    "exploreUrl": "玄幻::/c/xuanhuan.html\n都市::/c/dushi.html\n言情::/c/yanqing.html\n穿越::/c/chuanyue.html\n仙侠::/c/xianxia.html\n灵异::/c/lingyi.html\n悬疑::/c/xuanyi.html\n历史::/c/lishi.html\n科幻::/c/kehuan.html",
    "ruleSearch": {
      "bookList": "div.list2",
      "name": "h3 a@text",
      "author": "[itemprop=author]@text",
      "bookUrl": "h3 a@href",
      "coverUrl": "img@src",
      "intro": "[itemprop=description]@text"
    },
    "ruleExplore": {
      "bookList": "div.list2",
      "name": "h3 a@text",
      "author": "[itemprop=author]@text",
      "bookUrl": "h3 a@href",
      "coverUrl": "img@src",
      "intro": "[itemprop=description]@text"
    },
    "ruleBookInfo": {
      "name": "h1@text||[itemprop=name]@text",
      "author": "[itemprop=author]@text",
      "coverUrl": "[itemprop=image]@src",
      "intro": "[itemprop=description]@text",
      "tocUrl": "a[href$=list.html]@href"
    },
    "ruleToc": {
      "chapterList": "ul.list3 li a",
      "chapterName": "@text",
      "chapterUrl": "@href"
    },
    "ruleContent": {
      "content": "#content@text"
    }
  },
  {
    "bookSourceName": "笔趣阁经典（内置）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://www.biquge.tv",
    "enabled": true,
    "customOrder": 1,
    "searchUrl": "https://www.biquge.tv/modules/article/search.php?searchkey={{key}},{\"charset\":\"gbk\"}",
    "exploreUrl": "玄幻::/xuanhuanxiaoshuo/\n修真::/xiuzhenxiaoshuo/\n都市::/dushixiaoshuo/\n历史::/lishixiaoshuo/\n科幻::/kehuanxiaoshuo/\n排行::/paihangbang/",
    "ruleSearch": {
      "bookList": "table.grid tr!0||div.item",
      "name": "td.0 a@text||dt a@text",
      "author": "td.2@text||dt span@text",
      "bookUrl": "td.0 a@href||dt a@href",
      "coverUrl": "div.image img@src",
      "intro": "dd@text",
      "lastChapter": "td.1 a@text"
    },
    "ruleExplore": {
      "bookList": "div.item",
      "name": "dt a@text",
      "author": "dt span@text",
      "bookUrl": "dt a@href",
      "coverUrl": "div.image img@src",
      "intro": "dd@text"
    },
    "ruleBookInfo": {
      "name": "[property=og:novel:book_name]@content||#info h1@text",
      "author": "[property=og:novel:author]@content||#info p.0@text##作者：",
      "coverUrl": "[property=og:image]@content||#fmimg img@src",
      "intro": "[property=og:description]@content||#intro@text"
    },
    "ruleToc": {
      "chapterList": "#list dd a",
      "chapterName": "@text",
      "chapterUrl": "@href"
    },
    "ruleContent": {
      "content": "#content@text"
    }
  },
  {
    "bookSourceName": "笔趣阁升级版（内置）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://www.biquge7.com",
    "enabled": true,
    "customOrder": 2,
    "searchUrl": "https://www.biquge7.com/s?q={{key}}",
    "exploreUrl": "玄幻::/xuanhuan/\n都市::/dushi/\n历史::/lishi/\n科幻::/kehuan/\n完本::/finish/\n排行::/top/",
    "ruleSearch": {
      "bookList": "div.bookbox||div.item",
      "name": "h4.bookname a@text||dt a@text",
      "author": "div.author@text##作者：||dt span@text",
      "bookUrl": "h4.bookname a@href||dt a@href",
      "coverUrl": "img@src",
      "intro": "div.update@text||dd@text"
    },
    "ruleExplore": {
      "bookList": "div.item",
      "name": "dt a@text",
      "author": "dt span@text",
      "bookUrl": "dt a@href",
      "coverUrl": "div.image img@src",
      "intro": "dd@text"
    },
    "ruleBookInfo": {
      "name": "[property=og:novel:book_name]@content||h1@text",
      "author": "[property=og:novel:author]@content",
      "coverUrl": "[property=og:image]@content",
      "intro": "[property=og:description]@content"
    },
    "ruleToc": {
      "chapterList": "div.listmain dd a||#list dd a",
      "chapterName": "@text",
      "chapterUrl": "@href"
    },
    "ruleContent": {
      "content": "#chaptercontent@text||#content@text"
    }
  }
]
""".trimIndent()
}
