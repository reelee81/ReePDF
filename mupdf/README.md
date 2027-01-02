# MuPDF build for ReePDF

ReePDF uses its own build of the MuPDF Java bindings for Android instead of
the `com.artifex.mupdf:fitz` package from <https://maven.ghostscript.com>.
The build is MuPDF 1.28.7 with the forty-five patches in
[`patches/`](patches), modified for ReePDF on 2026-11-08, 2026-11-10,
2026-11-11, 2026-11-12, 2026-11-15, 2026-11-20, 2026-12-16, 2026-12-29,
2026-12-31 and 2027-01-01,
and with ReePDF's own object reader in [`reader/`](reader), which is built
into the same library.

## Modifications

1. `0001` — adds the missing JNI binding for
   `PDFDocument.setPageTreeCache(boolean)`. The Java method and the C
   function `pdf_set_page_tree_cache()` exist upstream, but the JNI
   implementation is missing, so the call fails with `UnsatisfiedLinkError`.
2. `0002` — adds `Context.releaseFreeMemory()`. It asks the Android
   allocator to return freed native memory to the system
   (`mallopt(M_PURGE_ALL)` from Android 14, `mallopt(M_PURGE)` from
   Android 9) and returns `false` where no such call exists (Android 8,
   non-Android builds). It does not empty the store.
3. `0003` — decodes JPEG 2000 (JPX) images at a reduced resolution when they
   are drawn scaled down. Upstream always decodes them at full resolution and
   scales afterward. The reduction is skipped for indexed images, JP2 files
   with a palette box and images with a color key, and the image is decoded
   again at full resolution if the reduced decode fails.
4. `0004` — adds `PDFDocument.clearXref()`, the Java binding of the C
   function `pdf_clear_xref()`. A document keeps every object it has parsed
   until it is closed; the call drops the cached objects that nothing else
   references, so they are parsed again from the file when needed. It must
   not be called on a repaired document (`wasRepaired()`), because repaired
   objects may not be parsed the same way from the file again.
5. `0005` — stops the long steps of an aborted page run early. Upstream
   notices a cookie abort only between two content stream operators. One
   long operator (decoding or scaling a large image, rasterizing a huge path,
   converting an image through a tint transform, building an ICC transform)
   therefore runs to its end after the abort. While a page is run with a cookie, the
   abort flag is now reachable from the context (and the calling thread):
   image decoding, the decode filters and readers, shading function sampling
   and ICC transform building throw an abort error, so nothing incomplete is
   stored; scaling, painting, blending, glyph drawing, path rasterizing,
   shading and color conversion stop early, because their result is only
   drawn. Pattern tiles and glyphs drawn during an abort are not cached, and
   an abort is never turned into a stored fallback (end of stream, substitute
   font, full resolution JPEG 2000 retry). When the color key step of a
   JPEG 2000 image fails, the decoded image is dropped too (upstream leaks
   it). Without an abort the output is unchanged. It needs `0006`–`0008`.
6. `0006` — adds `opj_set_abort_handler()` to OpenJPEG: the decoder asks the
   handler between code-blocks and every few rows of the wavelet, color and
   level shift steps, and fails when it returns true.
7. `0007` — adds `jbig2_ctx_set_abort_callback()` to jbig2dec: the decoder
   asks the callback during arithmetic and MMR decoding and fails when it
   returns non-zero.
8. `0008` — adds `cmsSetAbortCheck()` to lcms2: building a transform asks the
   check while resampling a CLUT and reversing a tone curve, and that step
   fails when it returns true. Each lcms2 context has its own check, so
   threads share nothing.
9. `0009` — decodes only the needed area of a JPEG 2000 (JPX) image when a
   part of it is drawn (a zoomed tile). Upstream always decodes the whole
   image (a zoomed tile of a 10200x14031 image needed about 2 GB). The area
   is decoded at the same reduced resolution as the whole image would be,
   placed on the same pixel grid, and subsampled with the same blocks, so
   tiles drawn from areas match each other and the whole image; the 90% rule
   of the image decode tuning does not apply to JPX images, and an area is
   not snapped to whole pixels again when it is scaled. The OpenJPEG stream
   skip callback returns the number of skipped bytes instead of the new
   position (skipping unused tiles of an area failed). Without an area
   request the output is unchanged. It needs `0010`.
10. `0010` — OpenJPEG decodes a requested area exactly like the same area of
    the whole image: the code-block margin for the 9/7 filter is 4 samples
    instead of 3 (tables F.2 and F.3 of the standard), and the buffer of the
    partial 5/3 transform is cleared.
11. `0011` — fixes the sub-pixel position of vertically flipped images in
    `fz_scale_pixmap_cached()`: the offset was taken from the bottom edge
    instead of the top, so an image at a fractional position was drawn as
    if mirrored around the half pixel. Images on whole pixels are unchanged.
12. `0012` — a sampled function no longer reads the second neighboring
    sample of an input whose weight is exactly zero (the input lies on a
    sample, or the dimension has a single sample). Upstream reads `2^m`
    samples for every evaluation of a function with `m` inputs, so a page with
    an 18-input shading function took seconds to draw. The result is
    bit-for-bit identical.
13. `0013` — a NaN function input is taken as the start of the function's
    domain in all four function types. Upstream lets NaN through the domain
    clamp; a sampled function then turns it into an array index, which reads
    outside the samples on x86 (ARM gives 0 and a NaN output). Numbers read
    from a PDF are never NaN, only computed inputs can be.
14. `0014` — `fz_reset_rasterizer()` resets an empty clip to an empty clip of
    zero size instead of multiplying the infinite coordinates of the empty
    rectangle by the antialiasing scale (a signed integer overflow). Nothing
    is drawn either way.
15. `0015` — the color values and steps of a mesh shading edge are converted
    to fixed point with saturation at the int limits (NaN as 0), and the
    steps are added with an explicit wrap-around. Upstream uses a plain cast,
    which overflows for an almost horizontal edge: x86 gives `INT_MIN`, ARM
    saturates. The result is now what ARM gave before, on every platform.
    Adds `fz_saturate_float_to_int()` to `draw-imp.h`.
16. `0016` — the tile range of a pattern is converted to int with the same
    saturation (upstream: a plain cast, which overflows for an empty area far
    from the pattern origin). It needs `0015`.

`0013`–`0016` remove undefined behavior found with UBSan on the test corpus
and with a random function test; on Android (ARM) the output is unchanged.

17. `0017` — a document remembers where the data of each inline image ends
    (8 bytes per image, at most 4 MB per document), so running the same
    content again copies the image data without decoding it. Upstream decodes
    every inline image on every run only to find its end. It is used only for
    images without a filter or with a single image filter, not for older
    document versions and not while a local xref is active. It is dropped
    whenever an object, a stream or the xref changes. The output is the same.
18. `0018` — a tiling pattern whose cell is larger than 8 million pixels in
    device space is drawn by drawing its repeats directly, not by drawing one
    cell into a tile and repeating the tile. Upstream does this only when the
    area needs a single repeat; at a high zoom a cell tile can be over the
    pixmap size limit (the page fails with "Overly large image") or take
    hundreds of MB. The repeats are placed exactly instead of on whole pixels,
    so their edges can be anti-aliased slightly differently.
19. `0019` — a number longer than the lexer buffer (255 characters in content
    streams, 65 535 in objects) is read to its end with a warning, and its
    first characters give its value. Upstream stops at the end of the buffer
    and reads the remaining digits as a new token, so a dictionary holding
    such a number cannot be parsed ("invalid key in dict") and a content
    stream operator gets wrong operands. Names that are too long were
    already truncated the same way.
20. `0020` — a change inside the dictionary of a stream (its `Length`,
    `Filter`, `DecodeParms` or the resources of a form) keeps the page maps.
    Upstream drops them on every change of an object in the document unless
    the change is marked as non-structural. As a result, every in-memory
    stream update (`pdf_update_stream()`) makes the next page lookup walk the
    whole page tree and load every page dictionary again. On a 30 000-page
    document, a page load then takes 57 ms instead of 3 ms, and the
    dictionaries stay in memory. A stream is never a node of the page tree.
21. `0021` — the PDF interpreter passes the advance of a vertical glyph with
    the sign fitz uses (positive for text that goes down, like
    `fz_advance_glyph()` and `fz_show_string()`). A PDF gives it as `w1`,
    which is negative for text that goes down, so the structured text device
    made every character of a vertical column a line of its own, with a box
    over the next character: selecting, copying and searching more than one
    character failed on vertical text. Drawing does not use the advance, so
    the rendering is unchanged.
22. `0022` — the box of a vertical character is one em wide, centered across
    on its vertical origin, starts at it and ends one advance further on. A
    PDF puts the vertical origin half the glyph width (from the width table
    of the font) right of and 880/1000 of the size above the glyph origin by
    default (`DW2`). Upstream starts the box one advance above the glyph
    origin (0.12 em above the glyph) and at the glyph origin across the
    column, so a digit or a Latin letter in a column got a box shifted
    sideways and the highlight of the column split into several quads. A
    font with its own vertical metrics (`W2`, or another `DW2`) still gets
    the default, because the device does not know them. It needs `0021`.
23. `0023` — adds `pdf_authenticate_password_bytes()` and its Java binding
    `PDFDocument.authenticatePasswordBytes(byte[])`. They check a password
    given as the exact bytes the encryption uses, without the conversion of
    `pdf_authenticate_password()` (to PDFDocEncoding for revisions 2 to 4,
    which drops the characters it does not have, and the SASLprep step for
    revisions 5 and 6). A file encrypted with the UTF-8 bytes of a
    non-ASCII password therefore opens. The bytes also do not depend on how
    the JVM passes text to native code (Android and desktop JVMs differ for
    characters outside the Basic Multilingual Plane). The bytes may contain
    zero bytes, and a null password is the empty password. The owner password
    is tried only where the user password is not the right one, because one
    check takes milliseconds in a file with AES-256; so the result does not
    tell whether both are the same. An empty owner password is refused, as by
    `pdf_authenticate_password()`, which is unchanged. Opening a document
    tries the empty password with the new function.
24. `0024` — a 1-bit image whose color space cannot be loaded (an unknown
    name, an `Indexed` color space without its lookup table, a `Separation`
    without its tint function) no longer makes saving fail. Since 1.28.7,
    saving with compression loads the color space of a 1-bit image to decide
    whether to compress it with the CCITT encoding, and an error in loading
    it stopped the whole save, although the file draws (without that image)
    and 1.28.6 saved it. ReePDF saves this way when it repairs a damaged
    file. Such an image is now not a bitmap: the error becomes a warning and
    the image is compressed like the others. Only a system error, such as
    running out of memory, still stops the save.
25. `0025` — copying a page or an object into another document (grafting)
    no longer fails on a reference to an object that the source does not
    have. Upstream throws, so the whole page or object is lost, although
    the PDF specification makes such a reference the null object and MuPDF
    draws the page so. The graft map also kept the size of the object table
    of the source from its first use, so an object that a repair found while
    copying could not be referenced either. Such a reference is now copied
    as null, and the map grows with the table. ReePDF copies pages this way
    when it repairs a damaged file.
26. `0026` — when a repair finds two objects with the same number, it takes
    the last one whole. An incremental update leaves the old object in the
    file. The repair corrected the stream lengths while it filled the object
    table, and the object it loaded for that stayed in the table, so the
    dictionary of the earlier stream was used with the data of the later
    one. A real file lost the bottom rows of a picture this way, and another
    one had no pages.
27. `0027` — a repair no longer keeps every object of the file in memory.
    Opening a damaged file with 30 000 pages took 930 MB; now it takes
    about as much as a sound file. An object that only the repair has loaded
    is dropped as soon as the repair is done with it. The objects that it
    changes (a wrong stream length) are marked, so `pdf_clear_xref_to_mark()`
    can be used on a repaired document, unlike `pdf_clear_xref()`.
28. `0028` — the AES tables are generated exactly once (`pthread_once()`).
    Upstream generates them at the first use and sets a plain flag, so two
    threads that need them first at the same time could work with half
    filled tables. On Windows the same needs `InitOnceExecuteOnce()`.
29. `0029` — lcms2 reads the time of a new color profile with `gmtime_r()`
    on every system but Windows. Without that the answer of `gmtime()` was
    read from a buffer that all threads share.
30. `0030` — what a content stream has begun stays its own. The path, the text
    object and the marked content of the page were one with those of the
    forms, soft masks and pattern cells it draws, so these could change what
    stood around them, on valid pages too: a text in a pattern cell moved the
    rest of the text painted with it, a path or a text that is painted with a
    pattern and clips as well did not clip, or stopped the drawing of the
    page, and what a damaged form left open cut or hid what came after it.
    All of it is now put aside while they run. A `cm` may stand before the
    `ET` of a text that clips (rendering modes 4 to 7), and without an `ET`
    such a text clips only together with the next one. A pattern cell is cut
    at its box also where it is not drawn as a tile, or stands aslant.
31. `0031` — nothing gets through from the marked content of a layer that is
    off. A form in it was still run, and an `EMC` too many in the form showed
    the rest of it; a Type 3 glyph that cannot be cached was drawn; and text
    with the invisible rendering mode was extracted. Such a form is not run
    any more, and the glyph and the text are left out like all other hidden
    text.
32. `0032` — an offset that no file can have (a `startxref` or a `Prev` of 8
    exabytes, for example) counts as damage, so the file is repaired like one
    with any other wrong offset. The system refuses such an offset, and
    upstream takes that for a system error, which stops the opening at once.
    Some file systems accept it, and only reading there fails; the mark of that
    error stayed on the file, so the repair could not read the end of the file.
    Seeking now clears it.
33. `0033` — one token that does not belong into a dictionary (a parenthesis
    or a number too many) is skipped with a warning. Upstream gives up the
    whole dictionary, and a page lost its contents that other readers draw. At
    a second such token, and at a word that stands between objects (the end
    of the dictionary is missing then), it still gives up: skipping any number
    of them swallowed the objects after it. An integer keeps its value when
    such a token follows it, and the key after two integers is read; upstream
    loses both.
34. `0034` — no item of the store is used after the lock that protects it has
    been released. Two functions read the found item once more, and a new item
    was linked into the list of a full store after other threads could already
    find and drop it, so drawing in one thread while another one emptied the
    store could crash. A new item is now in the hash table, in the list and in
    the size of the store before the lock is released for the first time.
35. `0035` — an item that is removed from the store (a font or a pattern that
    failed to load) is taken out of the size of the store too. Upstream forgets
    it, so the store believed to be fuller at every use of such a font.
36. `0036` — the tables that unpack 1-bit images are generated exactly once
    (`pthread_once()`), like the AES tables of `0028`.
37. `0037` — the built-in CMaps that extend another one are linked to it all at
    once, before the first one is used (`pthread_once()`). Upstream links each
    at its first use, the pointer first and the code space after it, so
    another thread could draw a text with a CMap that was not complete.
38. `0038` — `fz_available()` gives what the buffer of a stream still holds
    before it tells that the stream has ended. A filter can know with its last
    data that nothing follows (the one that looks for the end of a PDF stream
    with a wrong `Length` does), and then the rest of that data was lost where
    the next filter reads only a little at a time, as the AES filter does. The
    AES filter in its turn no longer drops what it has just decrypted when the
    last block after it is not whole or has a wrong padding.
39. `0039` — the data of a stream whose `endstream` is missing or broken ends at
    the `endobj`, or where the next object begins. Upstream reads on to the next
    `endstream` of the file when the `Length` is wrong too, so a page was drawn
    with the contents of the next one, and a repair lost the objects in between.
    The two words only count beside a line break or beside each other, because a
    text can be about them, and pdfTeX writes `% 1 0 obj` into the object streams
    that it does not compress. A `Length` that no file can have is now a wrong one
    like any other; it made the repair give up.
40. `0040` — a broken object is only lost itself. Upstream reads on from a string,
    an array or a dictionary that is not closed into the objects after it, often
    to the end of the file, and gives up the file if it has not seen a root yet.
    The repair now goes back to where such an object begins, and on from there
    word by word to its end. A broken object no longer takes the place of a whole
    one from the same save of the file, data without a dictionary does not stop the
    repair, one broken object in an object stream does not take the others with
    it, a whole number is read although the end of its object is broken, and a
    string longer than 16 MB is given up (one that is not closed took the rest of
    the file into the memory). It needs `0039`.
41. `0041` — several threads may use the fonts that a context keeps
    (`fz_new_base14_font()`, the fallback fonts). Upstream puts a font in its place
    without a lock and fills its tables (the boxes and numbers of its glyphs) when
    they are first needed, so a font could be loaded twice and a table seen half
    made. It uses the atomic builtins of GCC and Clang.
42. `0042` — a seek in a file to a place that its buffer of 4 KB still holds
    only moves the pointer. Upstream drops the buffer at every seek, and reading
    an object of a PDF seeks twice, mostly only a few bytes farther, so a file of
    many small objects was read several times over.
43. `0043` — a repair does not look for objects in a PDF (or FDF) that is attached
    without compression. Where the length of its stream cannot be used, as in
    every file that is cut inside it, or the object that holds it is broken,
    upstream takes the objects of the attached PDF for those of the file, and
    shows its page instead of a page of the document. The data now ends at the
    `endstream` of the stream that holds the attached PDF, or at the end of the
    file. It needs `0039` and `0040`.
44. `0044` — a repair does not believe the damaged index of an object stream.
    Upstream takes any number in it for the number of an object, and makes the xref
    that long: one damaged byte in a small file took up to 335 MB. The addresses in
    an index grow, so packed data is no use from the first pair on that breaks this
    order, and only an index that is in order to its end can make the xref longer.
    It needs `0040`.
45. `0045` — the store keeps the objects of two open documents apart. A font, a
    color space, a shading or a function that is written in place is found in it by
    comparing its text, references included, so upstream draws the second of two
    open documents with the fonts and colors of the first one where the text is the
    same, and can crash when the first one is closed meanwhile.

With `0028`, `0034`, `0036` and `0037` no static data of the library changes
after its first use, except places that nobody reads or that always get the
same value (the skip buffer of a stream, the white point of lcms2, a warning
flag of OpenJPEG).

Everything else in MuPDF is unchanged upstream code. The Java package stays
`com.artifex.mupdf.fitz`.

## The object reader

[`reader/reader.c`](reader/reader.c) gives the objects of a PDF to ReePDF's
own writer, which is Kotlin code in the `:pdf` module. It opens a file with
the exact bytes of a password, lists the pages, gives the text of an object
and the raw data of its stream, and makes the keys of a password-protected
file (the last four bytes are the permissions, highest byte first). It calls
only public MuPDF functions and works in a context of its own, with a memory
limit: at the limit every function returns `REEPDF_NO_MEMORY`.

A file without a readable page is repaired once. MuPDF repairs an encrypted file
before it has the key, so it cannot read the encrypted object streams then: such
a repair is done again with the key, also where the file opens without a
password. The pages are counted from the page tree itself,
whatever its `Count` says: an object of the tree is a node if its `Type` is
`Pages`, or if it has no `Contents` and its `Kids` hold a dictionary, and a page
otherwise. A page inherits from the nodes above it in that tree, not through its
`Parent`, which can be missing, wrong or a circle.

[`reader/reader_jni.c`](reader/reader_jni.c) and
[`ObjectReader.java`](reader/java/hu/reelee81/reepdf/mupdf/ObjectReader.java)
connect it to Java; everything else is in `reader.c`, so another platform can
call it directly.

The text of an object is PDF syntax with these rules, so that the writer can
change references and leave out entries without parsing it:

- a byte 1 stands before every reference (`\x01` `12 0 R`);
- a byte 2 stands before every key of the outermost dictionary;
- a string is always hexadecimal, and a space follows every name (MuPDF's
  compact form loses an empty name that a number follows);
- a page has the `Resources`, `MediaBox`, `CropBox` and `Rotate` it inherits;
- an object that does not exist is `null`.

The data of a stream up to 64 KB comes with the text. Any stream can be read in
blocks, as it stands in the file or decoded: `reepdf_open_stream()` starts at its
beginning, `reepdf_read_stream()` gives the next block, and loading an object
ends the reading. MuPDF finds the end of the data also when `Length` is wrong,
and what can be read of a damaged stream is given.

## Sources

`build.sh` downloads exactly these commits from
<https://github.com/ArtifexSoftware>:

- `mupdf` `7f219ad862f17bb33eb1f4f716a8c03c1b588d9e` (tag `1.28.7`; the
  build setup follows `mupdf-android-fitz` 1.28.5, the newest upstream
  Android release)
- the third-party submodules of that commit that the Android build uses,
  listed with their commits in `build.sh`

## Building

Requirements: Android NDK r30 (`30.0.16248370`), Android SDK platform
`android-37.0`, GNU make (the system one; the NDK's own make 4.3 hangs or
crashes on this makefile), JDK 9 or newer, git, python3, patch.

```
bash mupdf/build.sh          # fetch + build + desktop
bash mupdf/build.sh build    # only the AAR
bash mupdf/build.sh desktop  # only the Linux library for the unit tests
bash mupdf/build.sh clean    # delete work/mupdf_build
```

The build uses MuPDF's own `platform/java/Android.mk` (the same makefile the
upstream `mupdf-android-fitz` project builds), `APP_PLATFORM` android-26 (the
app's minimum SDK) and the ABIs `armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64`.
The result is `mupdf/dist/mupdf-fitz-<version>.aar`; `mupdf/dist/` is not
tracked by git.

The unit tests of `:pdf` and `:operations` run the same code on the computer.
They need `mupdf/dist/mupdf-linux-<version>.so`, the same library for Linux on
x86-64, built with the compiler of the machine (`build.sh desktop`, about two
minutes; it needs `jni.h` of the JDK). It is used only by the tests and is not
part of the app. On other systems the tests of these two modules are skipped.

## Checking for updates

```
bash mupdf/check_update.sh
```

It compares the version in `build.sh` with the newest MuPDF release tag on
GitHub (and shows the newest `mupdf-android-fitz` and Maven `fitz` versions).
If a newer release exists, it also reports whether upstream now contains each
fix (then that patch can be dropped) and whether each patch still applies to
the new release; files of the third-party submodules are taken from the
submodule commits of that release. `MUPDF_CHECK_TAG=<tag>` runs the same
check against a given release, for example the current one after editing a
patch. Exit code: 0 up to date, 3 newer release available, 1 error.

To rebase the patches on a new release, set its version and commits in
`build.sh` and fetch it (`bash mupdf/build.sh fetch`). Copy the source without
the `.git` folders into a new git repository, commit it, and apply the
patches with `git am`, fixing by hand the ones that do not apply. Then run
`git format-patch --zero-commit --no-signature` and replace the part of each
patch file after its `---` line with the new output; the header above that
line stays as it is. Every patch must then apply with `patch -p1` without
offset or fuzz, and the result must be the same as the git work tree.

## Verifying a build

The [`check`](check) folder holds the desktop checks that every MuPDF update
and every patch change goes through before the AAR is used. They build MuPDF
for Linux with the compiler of the machine and the defines of the Android
build (`TOFU_NOTO`, `TOFU_CJK`, `TOFU_SIL`, `AA_BITS=8`, no barcodes), as a
release build or with AddressSanitizer, UndefinedBehaviorSanitizer and
LeakSanitizer. They need GCC or Clang, GNU make, patch and python3. The test
corpus is any folder of PDF files and is not part of the repository; the
builds go to `work/mupdf_build/check`.

- `render.c` draws every page 1080 pixels wide and two 512-pixel tiles at
  three times that scale, extracts its text with the default options of the
  Java binding, and prints the MD5 sums of the pixels, of every block, line
  and character of the text, and of the lines and characters alone, so that
  a change in the grouping of the lines into blocks stands apart
  (`-m render`); lists the pages that use
  JPEG (and progressive JPEG), JPEG 2000 and JBIG2 images, shadings and ICC
  colors (`-m probe`); or aborts the drawing of a page at evenly spaced
  points of its drawing time, draws it again after each abort and compares
  the result with an uninterrupted drawing, so an abort must not leave a
  broken image, tile or glyph in the caches (`-m abort`).
- `password.c` opens a PDF with passwords given as hex bytes, through
  `pdf_authenticate_password()` and, when the build has it,
  `pdf_authenticate_password_bytes()`. [`passwords`](check/passwords) holds
  24 small encrypted files (revisions 2 to 6), one unencrypted file and
  their passwords in `manifest.json`.
- `save.c` repairs a PDF as ReePDF does: it copies every page into a new
  document through one graft map, gives a page without a usable `MediaBox`
  the default one, copies the annotations of the page through the same map
  without their references to the source (`/P`, `/Parent`, `/Popup`,
  `/IRT`; a widget keeps the field values it inherits), saves the copy with
  `decompress,compress`, and reports the skipped pages and the pages whose
  annotations could not be copied. [`save`](check/save) holds eleven small
  files: seven with a 1-bit image each (a gray image, an indexed one, an
  image mask and four whose color space cannot be loaded), three whose page
  refers to an object that is free, that the file does not have, or that
  only a repair finds, and one whose annotation refers to an object that
  the file does not have; `manifest.json` names the patch each file needs.
- `reader.c` reads a file with the object reader: every page, every object and
  every stream, decoded too unless it holds a picture, with a release after
  every 100 pages, and compares what every page inherits with what MuPDF finds
  by the `Parent` entries, which is the same where the page tree is whole
  (`walk`); or it reads it again and again while the first, the
  second … memory allocation fails (`refuse`; about 2000 of them, or as many as
  fit into ten minutes); every run must then end with `REEPDF_NO_MEMORY`,
  without a leak.
- `ubsan.supp` hides the known upstream UBSan reports of `crypt-aes.c` that
  the password check reaches and of `pdf-xref.c` that damaged files reach
  (a shift of -1 at the end of a cross-reference stream, and the address of a
  member of a null document when opening fails).
- `check.py` builds the variants and runs the checks:

```
python3 mupdf/check/check.py build NAME --source DIR [--patches DIR] [--skip NUMBER] [--sanitize]
python3 mupdf/check/check.py render NAME CORPUS OUT.jsonl [--exclude GLOB]
python3 mupdf/check/check.py compare --pair OLD.jsonl NEW.jsonl [--pair OLD.jsonl NEW.jsonl] [--save FILE]
python3 mupdf/check/check.py show OLD NEW CORPUS SAVED.json OUTDIR
python3 mupdf/check/check.py sites OLD.jsonl.san.json NEW.jsonl.san.json
python3 mupdf/check/check.py probe NAME CORPUS OUT.jsonl
python3 mupdf/check/check.py abort NAME CORPUS PROBE.jsonl OUT.jsonl
python3 mupdf/check/check.py password NAME_WITHOUT_0023 NAME_WITH_0023
python3 mupdf/check/check.py save NAME...
python3 mupdf/check/check.py reader NAME CORPUS OUT.jsonl [--passwords FILE] [--no-walk] [--damage N] [--refuse N]
```

After an update, with the source and the patches of the previous version
(its `build.sh` from git run with `MUPDF_WORK` set to another folder, its
patches from `git archive`):

1. Build the previous and the new version, each with and without the
   patches, render the corpus with all four, and compare the unpatched pair
   (old, new) and the patched pair (old, new) in one `compare` call. Every
   field that the update changes must be the same with and without the
   patches in both versions, and every field that the patches change must
   be the same in both versions; anything else means that the patches and
   the upstream changes interact, and `compare` lists it and fails. `show`
   draws the changed pages with both builds side by side for review.
2. Build the new version with and without the patches with `--sanitize`
   and render the corpus with both. AddressSanitizer and LeakSanitizer must
   report nothing, and `sites` must list no UBSan report that only the
   patched build has.
3. `probe` the corpus with a release build and run `abort` on its result
   with the patched sanitize build: no redraw may differ and nothing may
   leak.
4. Run `password` with a patched sanitize build without `0023` and one
   with it.
5. Run `save` with the patched sanitize build and with patched sanitize
   builds that each leave out one patch that `manifest.json` names: without
   the patch it needs, a file must fail to save, lose a page or lose its
   annotations, otherwise it must be saved whole, and every whole copy must
   draw like the original.
6. Run `reader` with the patched sanitize build: the whole corpus, a few
   thousand randomly damaged copies of its small files, and the refused
   allocations must give no report, no crash and no timeout.
7. The checks cover drawing, text extraction, passwords and the saved test
   files. Read the upstream changes to the other code ReePDF runs: saving
   and copying pages (`pdf-write.c`, `pdf-graft.c`), annotations and their
   appearances (`pdf-annot.c`, `pdf-appearance.c`), the editor's preview,
   which replaces whole streams (`pdf_update_stream()` in `pdf-xref.c`,
   `pdf-stream.c`, `pdf-object.c`), finding pages without the page tree
   cache, as the viewer and the thumbnails open documents (`render.c` keeps
   the cache; `pdf_lookup_page_loc()` in `pdf-page.c`), `pdf_clear_xref()`
   (`pdf-xref.c`), search and selection (`stext-search.c`) and the Java
   binding (`platform/java`).

## Publishing

Gradle looks for `mupdf-fitz-<version>.aar`, and for the unit tests
`mupdf-linux-<version>.so`, first in `mupdf/dist/`, then in the assets of the
GitHub release `mupdf` of this repository. The
version is the MuPDF version followed by `-reepdf` (`1.28.6-reepdf`). A
published asset is never replaced under the same name, because Gradle does
not download a fixed version again: if a changed build of an already
published MuPDF version has to be published, it gets a number
(`1.28.6-reepdf2`, `1.28.6-reepdf3`, …). Before publishing, the same name can
be rebuilt freely, because Gradle reads `mupdf/dist/` directly.

The build is reproducible: building the same version again with the same
tools gives a byte-identical file. The Linux library is built with the
compiler of the machine, so another compiler gives another file.

| Version          | SHA-256 of the AAR                                                 |
|------------------|--------------------------------------------------------------------|
| `1.28.6-reepdf`  | `37d10493d432db9cce5347768ffe94078b5373c684ab5433b15e83c9ef299cc2` |
| `1.28.6-reepdf2` | `f563508205887a1bc8c1eb3d6185c8964865d8a203a1fdf0745e1589ed221af0` |
| `1.28.6-reepdf3` | `694aec8a79800dab126c95dc74ee468cf343b56988825b23c39bcd7eccaa79d0` |
| `1.28.7-reepdf`  | `d074930204d026dd595774d95a16f68f214d8f5c12fdc89eb0902d603c599ea2` |
| `1.28.7-reepdf2` | `5163ddd906bac4dd1f3c15365ce5ef8790b1e9d631c7655c630f6ac1e8db738a` |
| `1.28.7-reepdf3` | `d88fea2b2539a8f2b58e1f1959c532ad57013b01ebac26bcebb971cbe5e62a92` |
| `1.28.7-reepdf4` | `2efe5346da16b98bd9efc622defdaf32237377e91e7fc251cdbc63529b7f4d5e` |
| `1.28.7-reepdf5` | `d1feeb00cf015dffc88f9004da1be60f9490cc1d473b2279500b717f23173241` |

| Version          | SHA-256 of the Linux library                                       |
|------------------|--------------------------------------------------------------------|
| `1.28.7-reepdf2` | `68543fe7aaf28a08cacb3d03a7537b8652f13a53df214c78a7bb242b06426040` |
| `1.28.7-reepdf3` | `6fce7b5ceeae14d88ac727b02769fe05db3bc47d15dc61b2636cc1256cc60fa8` |
| `1.28.7-reepdf4` | `368c51f2d1aa46285b7fcefeb6fdef87efc7dedb2ac1980a7f1c91d8ed17e90f` |
| `1.28.7-reepdf5` | `75098fd331de69e3e0cb79d9cb58665a7835e0b12c38bb2632540173fbeead1f` |

## License

MuPDF is Copyright (C) Artifex Software, Inc. and is licensed under the GNU
Affero General Public License version 3 or later. The patches, the object
reader and the build script are under the same license.
