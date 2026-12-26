package com.starreader.app.data.repo

/**
 * 星阅内置精选书源。各站可见的书目和章节取决于网络环境及原站权限。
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
    "bookSourceName":"MangaDex · 中文漫画",
    "bookSourceGroup":"内置精选",
    "bookSourceType":2,
    "bookSourceUrl":"https://api.mangadex.org",
    "enabled":true,
    "searchUrl":"/manga?title={{key}}",
    "exploreUrl":"中文更新::/manga",
    "ruleSearch":{"bookList":"data","name":"attributes.title","bookUrl":"id"},
    "ruleToc":{"chapterList":"data","chapterName":"attributes.chapter","chapterUrl":"id"},
    "ruleContent":{"content":"chapter.dataSaver"}
  },
  {
    "bookSourceName":"禁漫天堂（18+ · 实验）",
    "bookSourceGroup":"内置精选",
    "bookSourceType":2,
    "bookSourceUrl":"https://18comic.vip",
    "enabled":false,
    "loginUrl":"https://18comic.vip/",
    "exploreUrl":"首页::/&&最新::/albums?o=mr&page={{page}}&&热门::/albums?o=mv&page={{page}}",
    "searchUrl":"/search/photos?search_query={{key}}&page={{page}}",
    "ruleSearch":{"bookList":"a[href^=/album/]:has(img)","name":"img@alt||@title||@text","bookUrl":"@href","coverUrl":"img@data-original||img@src"},
    "ruleBookInfo":{"name":"h1@text||meta[property=og:title]@content","coverUrl":"meta[property=og:image]@content"},
    "ruleToc":{"chapterList":"a[href^=/photo/]","chapterName":"@text","chapterUrl":"@href"},
    "ruleContent":{"content":".scramble-page img@data-original||.scramble-page img@src"}
  },
  {
    "bookSourceName":"腾讯动漫（官方 · 含免费章节）",
    "bookSourceGroup":"内置精选",
    "bookSourceType":2,
    "bookSourceUrl":"https://ac.qq.com",
    "header":"{\"User-Agent\":\"${SourceEndpoints.TENCENTCOMIC_UA}\"}",
    "enabled":true,
    "customOrder":-5,
    "searchUrl":"https://ac.qq.com/Comic/searchList/search/{{key}}",
    "exploreUrl":"免费专区::/Comic/all/vip/1/search/hot/page/{{page}}&&人气漫画::/Comic/all/search/hot/page/{{page}}",
    "ruleSearch":{"bookList":"ul.mod_book_list li:has(a.mod_book_cover)","name":"a.mod_book_cover@title","bookUrl":"a.mod_book_cover@href","coverUrl":"img@data-original","lastChapter":".mod_book_update@text"},
    "ruleExplore":{"bookList":"li.ret-search-item","name":"a.mod-cover-list-thumb@title","bookUrl":"a.mod-cover-list-thumb@href","coverUrl":"img@data-original","lastChapter":".mod-cover-list-text@text"},
    "ruleBookInfo":{"name":"meta[property=og:novel:book_name]@content","coverUrl":"meta[property=og:image]@content","intro":"meta[property=og:description]@content"},
    "ruleToc":{"chapterList":".works-chapter-item a","chapterName":"@text","chapterUrl":"@href"}
  },
  {
    "bookSourceName":"包子漫画（国内直连）",
    "bookSourceGroup":"内置精选",
    "bookSourceType":2,
    "bookSourceUrl":"https://www.baozimh.org",
    "enabled":true,
    "customOrder":-4,
    "searchUrl":"https://www.baozimh.org/s?q={{key}}",
    "exploreUrl":"首页精选::/&&人气推荐::/hots&&最新上架::/newss&&全部类型::/manga",
    "ruleSearch":{"bookList":"a[href^=/manga/]:not(.exoads):has(img)","name":"img@alt||@text","bookUrl":"@href","coverUrl":"img@src"},
    "ruleExplore":{"bookList":"a[href^=/manga/]:not(.exoads):has(img)","name":"img@alt||@text","bookUrl":"@href","coverUrl":"img@src"},
    "ruleBookInfo":{"name":"h1@text","coverUrl":"meta[property=og:image]@content||main img@src","intro":"meta[name=description]@content"},
    "ruleContent":{"content":"#chapcontent img@src","useWebView":true}
  },
  {
    "bookSourceName":"拷贝漫画（海外线路）",
    "bookSourceGroup":"内置精选",
    "bookSourceType":2,
    "bookSourceUrl":"https://www.mangacopy.com",
    "header":"{\"User-Agent\":\"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36\",\"Referer\":\"https://www.mangacopy.com/\"}",
    "enabled":true,
    "customOrder":-3,
    "searchUrl":"https://www.mangacopy.com/api/kb/web/searchcl/comics?offset=0&platform=2&limit=20&q={{key}}",
    "exploreUrl":"热门排行::/comics?ordering=-popular&offset=0&limit=50&&最新更新::/comics?ordering=-datetime_updated&offset=0&limit=50&&热血::/comics?theme=rexue&ordering=-popular&&恋爱::/comics?theme=aiqing&ordering=-popular&&奇幻::/comics?theme=qihuan&ordering=-popular",
    "ruleSearch":{"bookList":"$.results.list[*]","name":"$.name","author":"$.author[0].name","bookUrl":"https://www.mangacopy.com/comic/{{$.path_word}}","coverUrl":"$.cover"},
    "ruleBookInfo":{"name":"h6@text||h1@text","coverUrl":"img.lazyload@data-src||meta[property=og:image]@content","intro":"p.intro@text"},
    "ruleContent":{"content":"ul.comicContent-list img@data-src||ul.comicContent-list img@src","useWebView":true}
  },
  {
    "bookSourceName":"快看 · 首页精选（免费话）",
    "bookSourceGroup":"内置精选",
    "bookSourceType":2,
    "bookSourceUrl":"https://www.kuaikanmanhua.com",
    "header":"{\"User-Agent\":\"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36\"}",
    "enabled":true,
    "customOrder":-2,
    "searchUrl":"/",
    "exploreUrl":"首页精选::/&&全部推荐::/tag/0&&恋爱::/tag/20",
    "ruleSearch":{"bookList":"a.tabLink, a.itemLink","name":".itemTitle@text","bookUrl":"@href","coverUrl":"img[src^=https]@src"},
    "ruleBookInfo":{"coverUrl":"meta[property=og:image]@content"},
    "ruleContent":{"content":".comicDetails img@src"}
  },
  {
    "bookSourceName":"xkcd 原站 · 英文短漫",
    "bookSourceGroup":"内置精选",
    "bookSourceType":2,
    "bookSourceUrl":"https://xkcd.com",
    "enabled":true,
    "customOrder":-1,
    "searchUrl":"/archive/",
    "exploreUrl":"最新短漫::https://xkcd.com/archive/",
    "ruleSearch":{"bookList":"#middleContainer a[title]","name":"@text","bookUrl":"@href"},
    "ruleToc":{"chapterList":"#middleContainer","chapterName":"#ctitle@text","chapterUrl":"a[href^=https://xkcd.com/]@href"},
    "ruleContent":{"content":"#comic img@src"}
  },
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
    "bookSourceName": "哔哩轻小说（轻小说·内置）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://www.linovelib.com",
    "loginUrl": "https://www.linovelib.com/login.php",
    "enabled": true,
    "customOrder": 5,
    "searchUrl": "https://www.linovelib.com/S6/,{\"method\":\"POST\",\"body\":\"searchkey={{key}}&searchtype=all\"}",
    "exploreUrl": "首页精选::/",
    "ruleSearch": {
      "bookList": "ol.book-ol li.book-li||ul.search-result li||li.search-result-list||div.search-result div.bookbox",
      "name": "h4.book-title@text||h2 a@text||h4 a@text||a[href*=/novel/]@text",
      "author": "span.book-author@text||.author@text||span.author@text",
      "bookUrl": "a.book-layout@href||h2 a@href||h4 a@href||a[href*=/novel/]@href",
      "coverUrl": "img@data-src||img@data-original||img@src",
      "intro": "p.book-desc@text||p.intro@text||.intro@text"
    },
    "ruleExplore": {
      "bookList": "li:has(a[href*=/novel/])",
      "name": "a[href*=/novel/]@text",
      "bookUrl": "a[href*=/novel/]@href",
      "coverUrl": "img@data-original||img@src"
    },
    "ruleBookInfo": {
      "name": "h1.book-name@text||h1@text",
      "author": ".au-name a@text||[property=og:novel:author]@content",
      "coverUrl": ".book-img img@src||[property=og:image]@content",
      "intro": ".book-dec p@text||[property=og:description]@content",
      "tocUrl": "a[href$=catalog]@href"
    },
    "ruleToc": {
      "chapterList": "ul.chapter-list li a||li.col-4 a",
      "chapterName": "@text",
      "chapterUrl": "@href"
    },
    "ruleContent": {
      "content": "#TextContent@text||#acontent@text"
    }
  },
  {
    "bookSourceName": "SF轻小说·菠萝包（轻小说·内置）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://book.sfacg.com",
    "loginUrl": "https://passport.sfacg.com/",
    "header": "{\"User-Agent\":\"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36\"}",
    "enabled": true,
    "customOrder": 6,
    "searchUrl": "https://s.sfacg.com/?Key={{key}}&S=1&SS=0",
    "exploreUrl": "畅销榜::/rank/month/sales/\n人气榜::/rank/month/click/\n新书榜::/rank/month/new/",
    "ruleSearch": {
      "bookList": "ul.Comic_Pic_List",
      "name": "strong a@text",
      "author": "li.1@ownText##综合信息：##/.*$",
      "bookUrl": "strong a@href",
      "coverUrl": "img@src",
      "intro": "li.1@text"
    },
    "ruleExplore": {
      "bookList": "div.rank-item||li:has(a[href*=/Novel/])",
      "name": "a[href*=/Novel/]@text",
      "bookUrl": "a[href*=/Novel/]@href",
      "coverUrl": "img@src"
    },
    "ruleBookInfo": {
      "name": "h1.title@text||h1@text",
      "author": ".author-name span@text",
      "coverUrl": ".summary-pic img@src",
      "intro": "p.introduce@text",
      "tocUrl": "a[href*=MainIndex]@href"
    },
    "ruleToc": {
      "chapterList": "div.catalog-list li a",
      "chapterName": "@title||@text",
      "chapterUrl": "@href"
    },
    "ruleContent": {
      "content": "#ChapterBody@text"
    }
  },
  {
    "bookSourceName": "思路克小说网（综合全本·内置）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://www.siluke520.com",
    "enabled": true,
    "customOrder": 7,
    "searchUrl": "https://www.siluke520.com/search.html,{\"method\":\"POST\",\"body\":\"s={{key}}\"}",
    "exploreUrl": "首页精选::/",
    "ruleSearch": {
      "bookList": "a.list",
      "name": "h4@text",
      "bookUrl": "@href",
      "coverUrl": "img@data-original||img@src",
      "intro": "div.info@text"
    },
    "ruleExplore": {
      "bookList": "li:has(a[href*=/books/])",
      "name": "a[href*=/books/]@text",
      "bookUrl": "a[href*=/books/]@href",
      "coverUrl": "img@data-original||img@src"
    },
    "ruleBookInfo": {
      "name": "[property=og:novel:book_name]@content||h1@text",
      "author": "[property=og:novel:author]@content",
      "coverUrl": "[property=og:image]@content",
      "intro": "[property=og:description]@content",
      "tocUrl": "a[href*=ml1.html]@href"
    },
    "ruleToc": {
      "chapterList": "a[href^=/books/][href$=.html]",
      "chapterName": "@text",
      "chapterUrl": "@href"
    },
    "ruleContent": {
      "content": "div.txt@text||#content@text",
      "nextContentUrl": "a:contains(下一页)@href"
    }
  },
  {
    "bookSourceName": "轻小说文库 · Wenku8（日轻·支持登录）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://www.wenku8.cc",
    "loginUrl": "https://www.wenku8.cc/login.php",
    "enabled": true,
    "customOrder": 8,
    "searchUrl": "https://www.wenku8.cc/modules/article/search.php?searchtype=articlename&searchkey={{key}},{\"charset\":\"GB18030\"}",
    "exploreUrl": "总点击榜::/modules/article/toplist.php?sort=allvisit&page={{page}}\n月点击榜::/modules/article/toplist.php?sort=monthvisit&page={{page}}\n最新入库::/modules/article/toplist.php?sort=postdate&page={{page}}",
    "ruleSearch": {
      "bookList": "table.grid tr!0||div[style*=width:373px]",
      "name": "td.0 a@text||b a@text",
      "author": "td.2@text||p:contains(作者)@text##作者:",
      "bookUrl": "td.0 a@href||b a@href",
      "coverUrl": "img@src",
      "intro": "p:contains(简介)@text##简介:"
    },
    "ruleExplore": {
      "bookList": "div[style*=width:373px]:has(a[href*=/book/])||table.grid td:has(b a[href]), table.grid td:has(a[title][href*=/book/])",
      "name": "b a@text||a[title]@text||a[title]@title",
      "author": "p:contains(作者)@text##作者:||td.2@text",
      "bookUrl": "b a[href*=/book/]@href||a[href*=/book/]@href||b a@href",
      "coverUrl": "img@src"
    },
    "ruleBookInfo": {
      "name": "span[style*=font-size:16px] b@text||h1@text",
      "author": "td:contains(小说作者)@text##小说作者：",
      "coverUrl": "img[src*=img.wenku8]@src",
      "intro": "span[style*=font-size:14px]@text",
      "tocUrl": "a[href$=index.htm]@href"
    },
    "ruleToc": {
      "chapterList": "td.ccss a",
      "chapterName": "@text",
      "chapterUrl": "@href"
    },
    "ruleContent": {
      "content": "#content@text"
    }
  },
  {
    "bookSourceName": "ESJ Zone（轻小说·支持登录）",
    "bookSourceUrl": "${SourceEndpoints.ESJZONE_SITE}",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "enabled": true,
    "customOrder": 10,
    "loginUrl": "${SourceEndpoints.ESJZONE_SITE}/my/login",
    "searchUrl": "/tags/{{key}}/{{page}}.html",
    "exploreUrl": "最新更新::/list-01/{{page}}.html\n原创新书::/list-22/{{page}}.html\n原创人气::/list-24/{{page}}.html\n原创收藏::/list-27/{{page}}.html",
    "ruleSearch": {"bookList":".card","name":".card-title a@text","bookUrl":".card-title a@href","author":".card-author a@text","coverUrl":".main-img [data-src]@data-src","lastChapter":".card-ep a@text"},
    "ruleBookInfo": {"name":".book-detail h2@text","author":".book-detail li:contains(作者) a@text","intro":".description@text","coverUrl":".product-gallery img@src"},
    "ruleToc": {"chapterList":"#chapterList a[href]","chapterName":"@text","chapterUrl":"@href","starAdapter":"esj"},
    "ruleContent": {"content":".forum-content@html"}
  },
  {
    "bookSourceName": "Novelia（轻小说·机翻）",
    "bookSourceUrl": "${SourceEndpoints.NOVELIA_SITE}",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "enabled": true,
    "customOrder": 11,
    "searchUrl": "${SourceEndpoints.NOVELIA_LIST}&query={{key}}&sort=2",
    "exploreUrl": "最新更新::${SourceEndpoints.NOVELIA_LIST}&sort=0\n人气完结::${SourceEndpoints.NOVELIA_LIST}&type=2&sort=1\n短篇::${SourceEndpoints.NOVELIA_LIST}&type=3&sort=1\nGPT 译本::${SourceEndpoints.NOVELIA_LIST}&translate=1\nSakura 译本::${SourceEndpoints.NOVELIA_LIST}&translate=2",
    "ruleSearch": {"bookList":"$.items[*]","name":"$.titleZh"},
    "ruleBookInfo": {"name":"$.titleZh","intro":"$.introductionZh"},
    "ruleToc": {"chapterList":"$.toc[*]","chapterName":"$.titleZh","chapterUrl":"$.chapterId","starAdapter":"novelia"},
    "ruleContent": {"content":"$.paragraphs[*]"}
  },
  {
    "bookSourceName": "Novalpie（韩轻小说）",
    "bookSourceUrl": "${SourceEndpoints.NOVALPIE_SITE}",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "enabled": true,
    "customOrder": 12,
    "loginUrl": "${SourceEndpoints.NOVALPIE_SITE}/",
    "searchUrl": "${SourceEndpoints.NOVALPIE_SEARCH}",
    "exploreUrl": "",
    "ruleSearch": {"bookList":"$.suggestions[*]","name":"$.raw_title","author":"$.author","coverUrl":"$.photo_url"},
    "ruleBookInfo": {"name":"$.title","intro":"$.description"},
    "ruleToc": {"chapterList":"$.data[*]","chapterName":"$.title","chapterUrl":"$.id","starAdapter":"novalpie"},
    "ruleContent": {"content":"article.reader-content@html"}
  },
  {
    "bookSourceName": "速读谷（内置）",
    "bookSourceGroup": "内置精选",
    "bookSourceType": 0,
    "bookSourceUrl": "https://www.sudugu520.com",
    "enabled": true,
    "customOrder": 9,
    "searchUrl": "https://www.sudugu520.com/i/sor.aspx?key={{key}}",
    "exploreUrl": "最新更新::/zuixin/{{page}}.html\n排行榜::/paihang/{{page}}.html\n玄幻小说::/xuanhuan/{{page}}.html\n仙侠小说::/xianxia/{{page}}.html\n都市小说::/dushi/{{page}}.html\n历史小说::/lishi/{{page}}.html\n军事小说::/junshi/{{page}}.html\n科幻小说::/kehuan/{{page}}.html\n言情小说::/yanqing/{{page}}.html\n完结小说::/wanjie/{{page}}.html",
    "ruleSearch": {
      "bookList": "div.item",
      "name": "div.itemtxt h3 a@text||div.itemtxt h1 a@text",
      "author": "div.itemtxt p a[href*=zuozhe]@text##作者：||div.itemtxt p:contains(作者)@text##作者：",
      "bookUrl": "div.itemtxt h3 a@href||div.itemtxt h1 a@href||a@href",
      "coverUrl": "img@src",
      "lastChapter": "div.itemtxt ul li a@text"
    },
    "ruleExplore": {
      "bookList": "div.item",
      "name": "div.itemtxt h3 a@text||div.itemtxt h1 a@text",
      "author": "div.itemtxt p a[href*=zuozhe]@text##作者：||div.itemtxt p:contains(作者)@text##作者：",
      "bookUrl": "div.itemtxt h3 a@href||div.itemtxt h1 a@href||a@href",
      "coverUrl": "img@src",
      "lastChapter": "div.itemtxt ul li a@text"
    },
    "ruleBookInfo": {
      "name": "div.itemtxt h1 a@text||div.itemtxt h3 a@text",
      "author": "div.itemtxt p a[href*=zuozhe]@text##作者：||div.itemtxt p:contains(作者)@text##作者：",
      "coverUrl": "div.item img@src",
      "intro": "div.des@text"
    },
    "ruleToc": {
      "chapterList": "#list ul li a||div.dir ul li a",
      "chapterName": "@text",
      "chapterUrl": "@href",
      "nextTocUrl": "#pages a.gr:contains(下一页)@href"
    },
    "ruleContent": {
      "content": "div.con@text"
    }
  }
]
""".trimIndent()
}

internal object SourceEndpoints {
    const val ESJZONE_SITE = "https://www.esjzone.cc"
    const val TENCENTCOMIC_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val NOVELIA_SITE = "https://n.novelia.cc"
    const val NOVELIA_PROVIDERS = "kakuyomu,syosetu,novelup,hameln,pixiv,alphapolis"
    const val NOVELIA_LIST = "/api/novel?page={{page0}}&pageSize=20&level=1&provider=$NOVELIA_PROVIDERS"
    const val NOVALPIE_SITE = "https://novalpie.cc"
    const val NOVALPIE_SEARCH = "/api/search/suggestions?kw={{key}}"
}
