# yolibro

An Android EPUB reader that reads books aloud: a library of your books, each one
remembering where you left it, the paragraph being read highlighted and followed on
screen, and reading that carries on with the screen off.

<p>
  <img src="docs/screenshots/phone-library.png" width="200" alt="Library: search, sort and filters; covers, authors and progress; the book being read aloud at the bottom">
  <img src="docs/screenshots/phone-reader.png" width="200" alt="Reading aloud on a sepia page with a serif font: the paragraph being read is highlighted; progress bar and read-aloud controls; the folded corner is a bookmark">
  <img src="docs/screenshots/phone-search.png" width="200" alt="Search inside the book: each place with its chapter and the words around it">
  <img src="docs/screenshots/phone-options.png" width="200" alt="Options: text size with a live preview; page (dark, sepia, light), font and line spacing">
</p>
<p>
  <img src="docs/screenshots/phone-contents.png" width="200" alt="Contents, with Go to bookmark at the top">
  <img src="docs/screenshots/phone-cover-listening.png" width="200" alt="Cover while listening: the book's cover and the chapter instead of the page, with the read-aloud controls">
  <img src="docs/screenshots/phone-lockscreen.png" width="300" alt="Lock screen: the book, the chapter and the time left in it, play/pause, back/next sentence around the progress bar, back/next paragraph">
</p>
<p>
  <img src="docs/screenshots/phone-kobo-connected.png" width="200" alt="Library with the Kobo plugged in: a bar says the Kobo is connected, with Open">
  <img src="docs/screenshots/phone-kobo-sync.png" width="200" alt="Kobo screen: a book at different places on the Kobo and in yolibro, each place with its chapter, opening words, percent and when; choose Kobo to yolibro, yolibro to Kobo or Leave; Sync">
  <img src="docs/screenshots/phone-kobo-books.png" width="200" alt="Kobo screen: books in yolibro linked to the Kobo, and books only on the Kobo, ticked to add to yolibro">
</p>

The library, reading aloud on a sepia page (with the bookmark's folded corner), search
inside a book, Options, the contents, the cover shown while listening, and the lock
screen while listening. Then Kobo
sync: the library when the Kobo is plugged in, a book at different places on each side
with the way to sync it, and the books linked or only on the Kobo. The books (and the
Kobo's contents) shown are samples made for these screenshots.

It is built on the read-aloud and reader code of
[yoreader](https://github.com/jorgonzalez/yoreader), an RSS reader by the same author.

## Download

**[yolibro-0.6.5.apk](https://github.com/jorgonzalez/yolibro/raw/main/releases/yolibro-0.6.5.apk)**
(Android 8.0 or newer). Open it on the phone and allow installing from that source
when asked. What's in each version: [CHANGELOG.md](CHANGELOG.md). All versions are
in [releases/](releases/).

SHA-256 of yolibro-0.6.5.apk: `bb6257dfd28c21cc9f272fe15e6a1938f6e7e35e6d4193115f4a5233c7e7e6b3`

### Voices

yolibro reads aloud with the phone's own text-to-speech voices, so how it sounds
depends on the voice chosen for each language in Android. With Speech Services by
Google (the usual engine), these are the author's favourites:

| Language | Voice |
| --- | --- |
| English | English (United States), Voice VI |
| Spanish | Spanish (Spain), Voice III |
| German | German (Germany), Voice III |

To choose one: Android Settings › Text-to-speech output (under Accessibility on some
phones) › the gear next to Speech Services by Google › Install voice data › the
language. Tick a voice to hear a sample and to make it that language's voice;
download it if asked, so it also works offline. If yolibro still uses the old voice,
close it and open it again.

## Current state

This is in version 0.6.6:

- Options: book text size, page (dark, sepia, light), font (sans, serif) and line spacing,
  with a live preview; the read-aloud languages
  (15 languages, as the phone's voices allow).
- Reading EPUB 2 and EPUB 3 files (`epub/EpubReader`): details, cover, chapters in
  reading order, table of contents (EPUB 3 nav or EPUB 2 NCX); DRM-protected books
  are refused.
- Open with yolibro / Share to yolibro: EPUBs from Files, Gmail or downloads are added and opened.
- Library: add EPUB files (several at once) from the phone, Drive or any storage app;
  the app keeps its own copy and lists each book with cover, author and progress,
  most recently read first. Duplicates are detected; a long press removes a book.
  Search by title or author, sort (recent, title, author, progress), filter (new,
  reading, finished).
- Reader: one chapter at a time in the chosen look (dark, sepia or light page; sans or
  serif; line spacing) and text size, with the book's images; contents (chapters and
  sections, opened around the chapter being read), previous/next chapter, links inside the book with Back to return, web links
  in the browser. Pages never go online.
- Search inside a book: every chapter, the words typed together and in order (or, if
  that finds nothing, all of them anywhere; case, accents and punctuation ignored);
  each place shows its chapter and the words around it; Back returns to where you were.
- Look up a word: select a word (or a few) in a book and tap Look up, first in the
  selection menu. It opens in a dictionary or translation app on the phone, any app
  that offers itself when text is selected (for example an offline dictionary such
  as Aard 2 or QuickDic, or a translator). yolibro asks which app the first time;
  change it in Options. yolibro itself stays offline.
- Each book remembers its place (chapter and paragraph at the top of the screen) and
  reopens there; the library shows each book's progress.
- Read aloud: from the place shown or where listening stopped, following the text on
  screen, chapter after chapter, also with the screen off; voice language, speed, back
  a sentence / next sentence, back a paragraph / next paragraph, pause and stop (play/pause,
  sentence and paragraph buttons also on the lock screen; tapping back again within 3
  seconds keeps stepping back); tap a paragraph to read from it.
- Cover while listening (Options): the book's cover and the chapter instead of the page
  while it's read aloud, with a button to switch to the text. The lock screen, media
  card and notification show the cover too. Under the title, the lock screen shows the
  chapter and the time left in it.
- Headphone, car and watch buttons: play/pause (also the single headset button), next and
  previous sentence.
- A pause between paragraphs when reading aloud, adjustable in Options.
- Quotes in a higher voice (Options, off by default): text between quotation marks is
  read a little higher, with a short pause after it, so dialogue stands out.
- Kobo: with the Kobo plugged into the phone (USB, Connect on the Kobo), see the books
  on it and add the ones you choose, as the Kobo's very same files, linked to them, at
  your page on the Kobo (a copy already in yolibro takes the Kobo's file instead of
  being duplicated). And send books from yolibro to the Kobo, converted to kepub (as
  Calibre does) so the Kobo keeps exact places; they go into a "yolibro" folder there.
  On every connect it lists the linked books at different places on each side,
  suggests the place further into the book, and syncs the way you choose per book
  (Kobo → yolibro or yolibro → Kobo, after a backup of the Kobo's database; writing
  can be turned off in Options). Nothing is installed on the Kobo.
- One bookmark per book: fold the page's top-right corner; Go to bookmark in Contents
  (a long press there removes it, with Undo).
- Note markers ("text[1]") are skipped when reading aloud, unless turned on in Options.
  Blanks and lines drawn with underscores ("____") are never read, nor "[...]" marks
  of cut text. Words in capitals are said as words when they can be (NATO, shouted
  lines like Death's in Good Omens) and spelled when they can't (HTML, USA); in Spanish,
  FAI, JONS and PAC are said as words too; no pause after initials ("A. J. Crowley") or
  after "U.S." when the sentence goes on; a short pause after list marks ("5) Am Ende").
  Energy units are said in words ("kWh": "kilovatio hora", "kilowatt hour"); the Spanish
  and German voices say well-known Italian names the Italian way (Giorgia, Puccini); a
  drawn-out "Awwwright" is read as "Aww-right".
- Progress bar (chapter or book) in the reader and on the lock screen, with the time
  left while listening; drag it to move. When it measures the chapter, a second bar
  at the very bottom shows the whole book (can be turned off in Options).
- Sleep timer: stop after this chapter, 2, 3 or 5 chapters, or 10 minutes to 1½ hours.

Coming next: editing a book's title, author and cover in the library (the file itself
is left as it is), with a way back to the book's own.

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
