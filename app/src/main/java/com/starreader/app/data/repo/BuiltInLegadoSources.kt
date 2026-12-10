package com.starreader.app.data.repo

/**
 * 星阅内置精选书源（均已实测连通、免代理直连、支持分类书单与目录正文解析）。
 * 首次进入「发现」页且无书源时自动注入；也可在「书源管理 → 内置书源」随时一键恢复。
 */
object BuiltInLegadoSources {

    /** Only migrate discovery rules matching the bundled originals. Imported edits take precedence. */
    internal val previousExplore = mapOf(
        "https://www.quanben.io" to Pair(
            "玄幻::/c/xuanhuan.html\n都市::/c/dushi.html\n言情::/c/yanqing.html\n穿越::/c/chuanyue.html\n仙侠::/c/xianxia.html\n灵异::/c/lingyi.html\n悬疑::/c/xuanyi.html\n历史::/c/lishi.html\n科幻::/c/kehuan.html",
            """{"bookList":"div.list2","name":"h3 a@text","author":"[itemprop=author]@text","bookUrl":"h3 a@href","coverUrl":"img@src","intro":"[itemprop=description]@text"}"""
        ),
        "https://www.biquge.tv" to Pair(
            "玄幻::/xuanhuanxiaoshuo/\n修真::/xiuzhenxiaoshuo/\n都市::/dushixiaoshuo/\n历史::/lishixiaoshuo/\n科幻::/kehuanxiaoshuo/\n排行::/paihangbang/",
            """{"bookList":"div.item","name":"dt a@text","author":"dt span@text","bookUrl":"dt a@href","coverUrl":"div.image img@src","intro":"dd@text"}"""
        )
    )

    /** 已被证实会返回“加载中/占位页”反爬空壳的旧内置源，启动时自动清理 */
    internal val retiredBuiltInUrls = setOf(
        "https://www.biquge7.com"
    )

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
    "exploreUrl": "[{\"title\":\"全站完本书库\",\"url\":\"/c/xuanhuan_{{page}}.html\",\"additionalUrls\":[\"/c/xianxia_{{page}}.html\",\"/c/dushi_{{page}}.html\",\"/c/yanqing_{{page}}.html\",\"/c/lishi_{{page}}.html\",\"/c/junshi_{{page}}.html\",\"/c/kehuan_{{page}}.html\",\"/c/lingyi_{{page}}.html\"]},{\"title\":\"热门精选\",\"url\":\"/\"},{\"title\":\"玄幻奇幻\",\"url\":\"/c/xuanhuan_{{page}}.html\"},{\"title\":\"武侠仙侠\",\"url\":\"/c/xianxia_{{page}}.html\"},{\"title\":\"都市\",\"url\":\"/c/dushi_{{page}}.html\"},{\"title\":\"言情\",\"url\":\"/c/yanqing_{{page}}.html\"},{\"title\":\"历史\",\"url\":\"/c/lishi_{{page}}.html\"},{\"title\":\"军事\",\"url\":\"/c/junshi_{{page}}.html\"},{\"title\":\"科幻\",\"url\":\"/c/kehuan_{{page}}.html\"},{\"title\":\"灵异\",\"url\":\"/c/lingyi_{{page}}.html\"}]",
    "ruleSearch": {
      "bookList": "div.list2",
      "name": "h3 a@text",
      "author": "[itemprop=author]@text",
      "bookUrl": "h3 a@href",
      "coverUrl": "img@src",
      "intro": "[itemprop=description]@text"
    },
    "ruleExplore": {
      "bookList": "div.list2, li[itemprop=itemListElement]",
      "name": "h3 a@text||a@text",
      "bookUrl": "h3 a@href||a@href",
      "author": "[itemprop=author]@text||.author@text",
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
    "exploreUrl": "热门排行::/paihangbang/\n玄幻奇幻::/xuanhuanxiaoshuo/1_{{page}}.html\n武侠仙侠::/xiuzhenxiaoshuo/2_{{page}}.html\n都市言情::/dushixiaoshuo/3_{{page}}.html\n历史穿越::/chuanyuexiaoshuo/4_{{page}}.html\n科幻::/kehuanxiaoshuo/6_{{page}}.html\n完本精选::/wanben/1_{{page}}",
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
      "bookList": ".l li:has(.s2 a), .box li:has(a[href~=/[0-9]+_[0-9]+/$])",
      "name": ".s2 a@text||a@text",
      "bookUrl": ".s2 a@href||a@href",
      "author": ".s5@text"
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
    "bookSourceName": "笔趣阁24（内置）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://www.bqg24.com",
    "enabled": true,
    "customOrder": 2,
    "searchUrl": "https://www.bqg24.com/search.html,{\"method\":\"POST\",\"body\":\"s={{key}}\"}",
    "exploreUrl": "玄幻::/fenlei/1_{{page}}/\n重生::/fenlei/2_{{page}}/\n都市::/fenlei/3_{{page}}/\n军史::/fenlei/4_{{page}}/\n网游::/fenlei/5_{{page}}/\n科幻::/fenlei/6_{{page}}/\n灵异::/fenlei/7_{{page}}/\n言情::/fenlei/8_{{page}}/",
    "ruleSearch": {
      "bookList": "div.item",
      "name": "dt a@text",
      "author": "div.btm@ownText",
      "bookUrl": "dt a@href",
      "coverUrl": "img@data-original||img@src",
      "intro": "dd@text"
    },
    "ruleExplore": {
      "bookList": "div.item",
      "name": "dt a@text",
      "author": "div.btm@ownText",
      "bookUrl": "dt a@href",
      "coverUrl": "img@data-original||img@src",
      "intro": "dd@text"
    },
    "ruleBookInfo": {
      "name": "h1@text||[property=og:novel:book_name]@content",
      "author": "[property=og:novel:author]@content",
      "coverUrl": "[property=og:image]@content||img@data-original",
      "intro": "[property=og:description]@content",
      "tocUrl": "a.chapterlist@href"
    },
    "ruleToc": {
      "chapterList": "a[rel=chapter]",
      "chapterName": "dd@text||@text",
      "chapterUrl": "@href",
      "nextTocUrl": "a.index-container-btn:contains(下一页)@href"
    },
    "ruleContent": {
      "content": "#content@text",
      "nextContentUrl": "a:contains(下一页)@href"
    }
  },
  {
    "bookSourceName": "笔趣阁70（内置）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://www.bqg70.com",
    "enabled": true,
    "customOrder": 4,
    "searchUrl": "https://www.bqg70.com/search.html,{\"method\":\"POST\",\"body\":\"s={{key}}\"}",
    "exploreUrl": "玄幻::/fenlei1/{{page}}.html\n仙侠::/fenlei2/{{page}}.html\n都市::/fenlei3/{{page}}.html\n历史::/fenlei4/{{page}}.html\n网游::/fenlei5/{{page}}.html\n科幻::/fenlei6/{{page}}.html",
    "ruleSearch": {
      "bookList": "div.item",
      "name": "dt a@text",
      "author": "div.btm@ownText",
      "bookUrl": "dt a@href",
      "coverUrl": "img@data-original||img@src",
      "intro": "dd@text"
    },
    "ruleExplore": {
      "bookList": "div.item",
      "name": "dt a@text",
      "author": "div.btm@ownText",
      "bookUrl": "dt a@href",
      "coverUrl": "img@data-original||img@src",
      "intro": "dd@text"
    },
    "ruleBookInfo": {
      "name": "h1@text||[property=og:novel:book_name]@content",
      "author": "[property=og:novel:author]@content",
      "coverUrl": "[property=og:image]@content||img@data-original",
      "intro": "[property=og:description]@content"
    },
    "ruleToc": {
      "chapterList": "a[rel=chapter]",
      "chapterName": "dd@text||@text",
      "chapterUrl": "@href"
    },
    "ruleContent": {
      "content": "#content@text",
      "nextContentUrl": "a:contains(下一页)@href"
    }
  }
]
""".trimIndent()
}
