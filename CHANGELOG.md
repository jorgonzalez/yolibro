# Changelog

Versions are `major.minor.patch`, set in `app/build.gradle.kts` (`appVersionName`).
The build number (Android `versionCode`) is the number of git commits, and every
build records its commit id; both show under About in Options.

## Unreleased

- First version, started from yoreader's read-aloud and reader code: an empty
  library, and Options with book text size and read-aloud languages.
- Reads EPUB 2 and EPUB 3 books: title, authors, language, cover, chapters in
  reading order and the table of contents. Books with DRM are recognised and refused
  with a clear message.
- Library: **Add books** picks one or more EPUB files (from the phone, Drive or any
  storage app); yolibro keeps its own copy, so the original can be moved or deleted.
  Each book shows its cover (or its title on a card), author and progress, most
  recently read first. Adding a book that's already there says so instead of
  copying it twice; a long press removes a book.
