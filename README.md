# Kompendium

A Wikipedia reader for the [Mudita Kompakt](https://mudita.com/products/phones/mudita-kompakt/):
black and white, calm, and made for turning pages. Articles are read like an e-book: an overview
with the title, the summary and the chapters as buttons, then chapter by chapter, page by page.

| Home | Article | Chapter | Menu |
|---|---|---|---|
| ![Home](docs/screenshots/01-home.png) | ![Article](docs/screenshots/05-article-start.png) | ![Chapter](docs/screenshots/09-chapter-2.png) | ![Menu](docs/screenshots/04-menu.png) |

The screenshots show the German interface with articles from the German Wikipedia.

## Features

- **Four tabs:** Home, Search, Tabs, Menu. The tab bar is always visible by default, also while
  reading; in the menu it can be limited to the four main screens.
- **Home:** a search button and the first three stories of "In the news" from the Wikipedia main page.
  A story lists its articles as buttons.
- **Articles:** an overview with the title, the lead picture, the whole lead section and the sections
  as buttons in Mudita Mindful Design. Literature, web links and references are listed apart as
  "Appendix". The infobox becomes a "Key facts" chapter.
- **Chapters like an e-book:** the header names the chapter; outlined buttons "← C1" and "C3 →" go
  to the previous and next chapter, and in the first chapter the left button opens the overview.
  Tapping the title opens the overview as well. The page number is shown below the text.
- **Turning pages like the Bible app for the Kompakt:** text is split into pages at line boundaries,
  and a heading never ends a page. Pages turn by swiping (left or up goes forward, right or down goes
  back) or with the volume keys. Past the last page the next chapter opens; going back lands on the
  end of the previous one.
- **Typesetting:** article text is justified and hyphenated with the rules of the article's language;
  both can be switched off in the menu.
- **Links** have a dashed underline and open the article in the same tab; "Back" returns to where
  you were.
- **Tabs** keep chapter and page and stay readable without internet.
- **Downloads:** the download button next to "C1 →" in an article's overview keeps the article
  with its pictures on the phone; downloads are listed in the menu, where they can be removed.
  A downloaded article is refreshed when it is opened again with internet.
- **Pictures** can be switched on and off; by default they are collapsed and load with "Show picture".
- **Menu** with pages for downloads, pictures, text (justified text, hyphenation, text size),
  controls (tab bar, volume keys: volume down or up turns forward, or off), language, storage
  (clearing the cache) and about. Lists, dividers and scrollbar follow Mudita Mindful Design.
- **Languages:** the interface (English or German) and the Wikipedia of articles, search and news
  are chosen separately; by default both follow the language of the phone.

## Building

Needs JDK 17 or newer and the Android SDK (compileSdk 37).

```sh
./gradlew :app:assembleDebug          # debug APK
./gradlew :app:testDebugUnitTest      # tests; screenshots are written to app/build/shots
```

A signed release APK takes the signing data as Gradle properties:

```sh
./gradlew :app:assembleRelease -Pkompendium.storeFile=… -Pkompendium.storePassword=… \
  -Pkompendium.keyAlias=… -Pkompendium.keyPassword=…
```

## How it works

Kotlin, Jetpack Compose and [Mudita Mindful Design](https://github.com/mudita/MMD) (MMD) for the
controls. Articles come as Parsoid HTML from Wikipedia's REST interface
(`/w/rest.php/v1/page/{title}/html`) and are taken apart with Jsoup into paragraphs, lists, pictures
and table rows; the news come from the feed `/api/rest_v1/feed/featured`. Coil loads the pictures,
OkHttp does the networking. Texts of the interface live in `app/src/main/res/values*/strings.xml`.

## Content

Wikipedia's texts are licensed under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); the app names source and licence
under every article. The screenshots above show parts of the German article "Honigbienen" and of
"In den Nachrichten" on the German Wikipedia. Wikipedia is a registered trademark of the Wikimedia
Foundation; Kompendium is not a service of the Wikimedia Foundation.
