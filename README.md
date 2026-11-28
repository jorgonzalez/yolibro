# yolibro

An Android EPUB reader that reads books aloud: a library of your books, each one
remembering where you left it, the paragraph being read highlighted and followed on
screen, and reading that carries on with the screen off.

It is built on the read-aloud and reader code of
[yoreader](https://github.com/jorgonzalez/yoreader), an RSS reader by the same author.

## Current state

Early work, not yet released. What works so far:

- Options: book text size (with a live preview) and the read-aloud languages
  (15 languages, as the phone's voices allow).
- Reading EPUB 2 and EPUB 3 files (`epub/EpubReader`): details, cover, chapters in
  reading order, table of contents (EPUB 3 nav or EPUB 2 NCX); DRM-protected books
  are refused.
- Library: add EPUB files (several at once) from the phone, Drive or any storage app;
  the app keeps its own copy and lists each book with cover, author and progress,
  most recently read first. Duplicates are detected; a long press removes a book.

Coming next, in order: the reader, reading aloud
through chapters, and remembering each book's position.

Only DRM-free EPUB files are supported.

## Build

Android Studio, or from the command line (JDK 17 or 21):

```
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/yolibro-<version>-debug.apk
./gradlew :app:testDebugUnitTest    # unit tests
```

Requires Android 8.0 (API 26) or newer.

## License

GPL-3.0, see [LICENSE](LICENSE).
