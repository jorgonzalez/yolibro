# Changelog

Versions are `major.minor.patch`, set in `app/build.gradle.kts` (`appVersionName`).
The build number (Android `versionCode`) is also set there, by hand, and raised by 1
in every release (F-Droid reads it from that file; earlier builds counted git commits).
Every build records its commit id; both show under About in Options.

## Unreleased

- Read aloud no longer pauses after less common Spanish titles such as "Dña.",
  "Excmo." or "Gral.", and the Spanish voice says titles in full ("la Sra. García"
  → "la señora García", "doctor", "usted"...).

- Quotes in a higher voice: the pauses around a quote are always the same length
  (a little longer than before, more after a quote that ends a sentence); they
  changed with the punctuation, and "¿Y si llueve?»." ran into the next words.

- The Spanish voice no longer says "hachazos" or "hacha" with a "j" sound ("jachazos"):
  their h is silent. "Hachís" is still said with it, as it should be.

## 0.6.6 - 2026-12-17 (build 127)

- Pause on the lock screen (or headphones) works while reading is still starting,
  just after Listen or Play, or as the next chapter begins: it used to be ignored,
  or undone by the next chapter starting.
- The Spanish and German voices say well-known Italian names the Italian way:
  "Giorgia" no longer sounds like "Jiorjia" (also Giuseppe, Luigi, Francesca, Puccini,
  Michelangelo and others).
- Read aloud says energy units in words instead of spelling them: "KWh" is
  "kilovatio hora" in Spanish, "kilowatt hour" in English, "Kilowattstunde" in German
  (also MWh, GWh, TWh, and kW, MW, GW after a number; Spanish, English, German,
  Italian, French, Portuguese and Dutch).
- Read aloud says a drawn-out sound run into a word as the sound and then the word:
  "Awwwright" is read as "Aww-right", "Ohhhkay" as "Ohh-kay".
- The Spanish voice says three-letter acronyms that read like a word ("PAC", "PIB",
  "NIF") instead of spelling them out; "USA", "VIH", "SOS" or "DGT" are still spelled.
- Read aloud no longer pauses after "U.S.", "a.m." or "..." when the sentence
  goes on in lowercase ("the U.S. government"): only a capital starts a new sentence.
- Read aloud no longer drops the first words after a heading when it moves on to the
  next chapter or part by itself ("I think," in Good Omens): the audio is now kept fed
  on its own thread, so a busy screen can't make it run dry.

## 0.6.5 - 2026-12-13 (build 126)

- Times left over an hour no longer show "2 h 60 min"; they round up to "3 h 00 min".
- Read aloud no longer clips the first word of a line in blocks of short lines
  (vocabulary lists, dialogue): when the voice falls behind, a short silence fills
  the gap instead.
- Read aloud in Spanish says acronyms like FAI as a word, and JONS with a Spanish
  "j" (it sounded like "yons").
- Quotes in a higher voice: shorter pause before a quote.
- The lock screen player shows the time left in the chapter under the book's title
  ("Chapter 3 · 12 min left"), instead of the chapter's number.
- A long press on Go to bookmark in Contents removes the bookmark from any page
  (with Undo).
- Read aloud makes a short pause after list marks such as "5)" or "b)", as in
  "5) Am Ende des Kapitels hören".

## 0.6.4 - 2026-12-11 (build 125)

- F-Droid: release builds no longer carry Google's dependency list, and always show
  their plain commit id (no "-dirty") under About.
- Quotes in a higher voice: the period or comma right after a quote is no longer
  read out loud on its own ("period"); it is read together with the quote.

## 0.6.3 - 2026-12-10 (build 124)

- New option (Options → Quotes, off by default): read quotes and dialogue between
  quotation marks (“ ”, « », „ “, » «, ‘ ’) in a slightly higher voice, with a short
  pause before and after, so they stand out as when a person reads aloud.

## 0.6.2 - 2026-12-10 (build 123)

- Read aloud skips the "[...]" and "(...)" that mark text cut from a quote.
- Read aloud no longer pauses after an initial in a name, as in "George W. Bush".
- Read aloud says words in capitals, such as NATO, UNESCO or STRASSE, as words
  instead of spelling them out letter by letter. Ones that can't be said as a word,
  like HTML or PSOE, and short ones like USA are still spelled. Shouted lines in
  capitals (Death in Good Omens) are read as words throughout.
- The library and the reader now show the same percentage for a book. The library
  rounded (27%) where the reader cut off (26%); a place taken from the Kobo kept the
  Kobo's own percentage (30% in the library for a page the reader counts as 24%);
  and opening a book could briefly show or save a rougher figure, counted in
  chapters, before the book was measured.
- Read aloud: the first word of a paragraph was sometimes cut off in books with lots
  of short paragraphs, such as dialogue or word lists. The voice now prepares about
  a minute of text ahead, not just the next two pieces, so it no longer runs out.

## 0.6.1 - 2026-12-06 (build 122)

- The library's progress for a book now matches the book progress bar in the reader.
  Both count characters, so a long chapter counts for more than a short one. The library
  used to count chapters, so it could show 24% while the reader showed 27%.

## 0.6.0 - 2026-12-06 (build 121)

- Look up a word: select a word in a book and tap Look up (first in the selection
  menu) to open it in a dictionary or translation app on the phone. yolibro asks
  which app the first time; change it in Options, under Dictionary.
- Read aloud no longer reads out blanks and lines drawn with underscores
  ("____"). They still show on the page.
- Kobo sync: a book finished on the Kobo now shows as finished and is suggested
  "Kobo → yolibro", which puts yolibro at the end of the book. Before, the Kobo
  had often cleared its place on finishing, so it showed as "not opened" and only
  "yolibro → Kobo" was offered.

## 0.5.0 - 2026-12-04

- Cover while listening: a new switch in Options › Progress bar shows the book's
  cover (and the chapter) instead of the page while it is read aloud. The button at
  the top switches to the text, still following the voice, and back.
- The lock screen, the media card and the notification now show the book's cover.
- Fixed: syncing a place to the Kobo could send it to the wrong chapter. When the place
  was at the very top of a chapter, yolibro wrote only the chapter's file, and in books
  where one file holds several chapters the Kobo then opened at the first of them. It
  now always points at a sentence, and both ways it measures how far into a file a place
  is over the whole file (as the Kobo does), not one chapter of it.
- Sync now suggests the place further into the book, not the one read last. Reading on
  the Kobo and then listening in yolibro from an older place no longer sends the Kobo
  back. Each book can still be synced the other way, or left.
- Fixed: a book listened to the end opened on a blank page. Looking for the place to
  show went through a billion paragraph numbers one by one and hung the page.
- Contents opens with the chapter being read in the middle of the list (near the end of
  a book, as close as the list allows), and stops below the top bar, so the book and
  chapter stay in view.
- Going back a sentence or paragraph is easier: another tap within 3 seconds always
  steps back once more, instead of having to come within the first moment of the sentence.

## 0.4.0 - 2026-12-01

- Book progress at the bottom: a second, thin bar at the very bottom of the reader
  shows how far you are in the whole book (and, while listening, the time left; drag
  it to move). It's on by default when the main bar measures the chapter; turn it
  off in Options › Progress bar.
- Fixed: the first word of a paragraph could still be half heard ("ando" for
  "Cuando"). Reading aloud now plays one continuous stream for the whole session,
  pauses included, instead of starting a new player for each piece of speech.
- Search inside a book finds the words together and in order first ("En Sevilla"
  finds that phrase, not every paragraph with "en" and "Sevilla"), from the start of
  a word; only if there's no such place does it look for all the words anywhere.
- Kobo: plug your Kobo into the phone (USB cable, then Connect on the Kobo) and open
  Kobo from the library. After allowing yolibro to use the Kobo once, it lists the
  books on the Kobo, with a search, and adds the ones you tick: the Kobo's very same
  files, linked to them. A book you add starts at your page on the Kobo. If another copy of it is
  already in yolibro, that one takes the Kobo's file instead of a second copy being
  added, and keeps whichever place was read more recently. A second copy added before
  this can be merged into the earlier one from the same screen. A bar in the library
  says when the Kobo is connected. Nothing is installed or changed on the Kobo.
- Send books to the Kobo: on the Kobo screen, tick books under "In yolibro, not on your
  Kobo" and send them. yolibro turns each into a kepub (Kobo's own kind of EPUB, as
  Calibre sends them: the same text, with markers Kobo uses to remember the exact
  place), copies it into a "yolibro" folder on the Kobo and uses that same file itself,
  keeping your place. The Kobo adds them when you unplug it. Calibre doesn't know about
  books sent this way.
- Sync places with the Kobo: each time the Kobo is connected, its screen lists the
  linked books that are at different places on each side (chapter, first words, how
  far and when), suggests syncing from the one read last, and lets you choose per book:
  Kobo → yolibro, yolibro → Kobo, or leave it. Writing a place to the Kobo goes into
  its own list of books, as Calibre does, after a backup (on the phone and next to it
  on the Kobo); the Kobo opens there once unplugged. Options › Kobo can turn writing
  off.

## 0.3.1 - 2026-11-30

- Fixed: the first word of a paragraph was sometimes cut off when reading aloud. The
  pause between paragraphs is now silence inside the speech, so the sound never stops
  and has to start again.

## 0.3.0 - 2026-11-29

- Headphone, car and watch buttons control reading: play/pause (also the single
  headset button), and next/previous sentence. yolibro now plays the speech itself
  (the voice writes it a few sentences ahead), so Android sends those buttons to it.
- Search inside a book (magnifier in the reader's top bar): every chapter, all the
  words, ignoring case and accents; each place shows its chapter and the words around
  it. Opening one goes to that paragraph, and Back returns to where you were.
- Reading look in Options › Reading: page Dark, Sepia or Light; Sans or Serif font;
  Compact, Normal, Relaxed or Wide line spacing. Changes show at once in the preview
  and in the book, without losing your place.
- Chapter titles that a book splits over several short lines ("1" / "Los comienzos de
  la guerra social:" / "1931-1933") are no longer shown and read twice.
- Library: search by title or author (accents and capitals don't matter), sort by
  recently read, title, author or progress ("The", "El", "A"… are ignored when sorting
  by title; the choice is remembered), and show all, new, reading or finished books.
- Open EPUB files with yolibro from Files, Gmail or a browser's downloads, or share
  them to it from any app: they're added to the library (once) and a single book opens
  straight away.

## 0.2.0 - 2026-11-29

- Uses less battery: the speech engine is released a minute after reading stops (or
  ten minutes into a pause) instead of staying active for hours; the notification is
  only updated when what it shows changes, not at every paragraph; and the reader
  stops following the voice while the screen is off.
- The first word after starting, resuming or jumping is no longer clipped: a quarter
  second of silence lets the audio output (Bluetooth especially) wake up first.
- Book text is justified, like a printed page, with hyphenation in the book's
  language so the spaces between words don't stretch; headings stay left-aligned.
- Note markers such as "text[1]" or a superscript ¹ are no longer read aloud (they stay on
  the page and can still be tapped to open the note). Options › Notes › Read note
  numbers turns them back on.
- Progress bar: above the reader's bottom controls and in the lock-screen player, with
  an estimate of the time left while listening; tap or drag it to move reading there.
  Options › Progress bar: Chapter (default) or Book.
- Lock screen and notification panel: besides play/pause and back/next sentence, the
  player now has back a paragraph « and next paragraph ».
- "Mr. Deckard", "Dr. Bryant" and similar titles are read without the pause of a
  sentence's end (English voices), and back/next sentence no longer stop at them
  (also Spanish "Sr.", "Sra.", "Dra."…).
- Each read-aloud language keeps its own speed: speeding up the Spanish voice doesn't
  change the English one. Switching language switches to that language's speed (a
  language never adjusted starts at the speed used so far).
- Bookmark: tap the page's top-right corner to fold it over like a dog-eared page and
  bookmark that page (one bookmark per book; a new one replaces it). The corner shows
  folded whenever you're on the bookmarked page; tap it again to remove the bookmark
  (with Undo). **Go to bookmark** is at the top of Contents, and Back returns to where
  you were.
- Reading aloud pauses between paragraphs (twice as long after a chapter's title), so
  the end of a paragraph can be heard. Options › Pause between paragraphs: None,
  Short, Medium (default), Long or Very long.
- Tap a paragraph to start reading aloud from it; while listening, a tap jumps there
  (and resumes, if paused). Taps on links still follow the link.
- Back a paragraph / next paragraph buttons (« ») next to the sentence buttons: back
  restarts the paragraph being read (pressed again right after it starts: the one
  before); next skips to the following paragraph, or the next chapter after the last.
- Books that keep several chapters in one file (common in books converted from PDF or
  other formats) are now split into their real chapters, following the table of
  contents: the header shows the chapter you're in, Previous / Next and the counter
  go chapter by chapter, and the sleep timer and progress count real chapters.
- Starting to read (Listen, or tapping a paragraph) no longer makes the page jump to
  the chapter's top and back first.

## 0.1.0 - 2026-11-28

First version.

- Started from yoreader's read-aloud and reader code; Options has the book text size
  and the read-aloud languages.
- Reads EPUB 2 and EPUB 3 books: title, authors, language, cover, chapters in
  reading order and the table of contents. Books with DRM are recognised and refused
  with a clear message.
- Library: **Add books** picks one or more EPUB files (from the phone, Drive or any
  storage app); yolibro keeps its own copy, so the original can be moved or deleted.
  Each book shows its cover (or its title on a card), author and progress, most
  recently read first. Adding a book that's already there says so instead of
  copying it twice; a long press removes a book.
- Reader: tap a book to read it, one chapter at a time, in the app's dark style and
  your chosen text size, with the book's own images. **Contents** jumps to any
  chapter or section; **Previous** / **Next** move between chapters. Links inside
  the book (footnotes, cross-references) open where they point, and Back returns to
  where you were; web links open in the browser. Books never load anything from the
  internet.
- Each book remembers where you were: the chapter and the paragraph at the top of the
  screen, saved as you read (also when you leave the app or it's closed), and the
  book opens there again. The library shows how far through each book you are.
- Read aloud: **Listen** in the reader reads the book from the paragraph at the top of
  the screen (or from the exact sentence where listening stopped), highlighting and
  following the paragraph being read, turning the page with each chapter and carrying
  on into the next chapter by itself, also with the screen off. The controls: voice
  language, speed − / +, back a sentence (twice quickly: the sentence before), play /
  pause, next sentence, and stop. The lock-screen and notification controls have back
  a sentence, play/pause and next sentence too. While listening, the library shows
  what's playing at the bottom, with its controls; tap it to go back to the book.
- The place reached while listening is saved as you go (also if the app is closed),
  so the book and the next Listen continue from that sentence.
- Sleep timer: the moon button in the read-aloud controls stops reading at the end of
  this chapter, after 2, 3 or 5 chapters, or after 10 minutes to 1½ hours; it shows
  what's left. When it stops after a number of chapters, the next Listen starts the
  following chapter; after minutes, it continues from the sentence where it stopped.
