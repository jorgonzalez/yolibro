# Changelog

Versions are `major.minor.patch`, set in `app/build.gradle.kts` (`appVersionName`).
The build number (Android `versionCode`) is the number of git commits, and every
build records its commit id; both show under About in Options.

## Unreleased

- First version, started from yoreader's read-aloud and reader code: an empty
  library, and Options with book text size and read-aloud languages.
- Reads EPUB 2 and EPUB 3 books: title, authors, language, cover, chapters in
  reading order and the table of contents. Books with DRM are recognised and refused
  with a clear message. (Not visible in the app yet: the library comes next.)
