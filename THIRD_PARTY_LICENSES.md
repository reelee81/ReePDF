# Third‑party libraries and licenses

This project uses several third‑party libraries.  
Below is a non‑exhaustive but important list of runtime and test dependencies,
together with the license that applies to each upstream project.

For the full license texts, please refer to the linked pages.

---

## Core runtime libraries (Apache License 2.0)

These libraries are part of AndroidX and are covered by
the **Apache License 2.0**:

- `androidx.core:core-ktx:1.20.0`
- `androidx.appcompat:appcompat:1.8.0`
- `androidx.activity:activity:1.13.1`
- `androidx.fragment:fragment:1.9.2`
- `androidx.lifecycle:lifecycle-runtime:2.11.1`
- `androidx.autofill:autofill:1.3.0`

Many additional transitive AndroidX modules may also be pulled in at build time.
They are usually licensed under Apache 2.0 as well.

References (examples):
- <https://developer.android.com/jetpack/androidx>
- <https://www.apache.org/licenses/LICENSE-2.0>


## Compose Multiplatform (Apache License 2.0)

The app's screens (the main screen, the PDF viewer and editor, the signature
placement screen and the crop screen; module `:viewer`) are built with
**Compose Multiplatform 1.13.0** by JetBrains:

- `org.jetbrains.compose.runtime:runtime:1.13.0`
- `org.jetbrains.compose.foundation:foundation:1.13.0`
- `org.jetbrains.compose.ui:ui:1.13.0`
- `org.jetbrains.compose.components:components-resources:1.13.0`

On Android these modules pull in the matching Jetpack Compose libraries
(`androidx.compose.*`), which are also licensed under the Apache License 2.0.

References:
- <https://github.com/JetBrains/compose-multiplatform>
- <https://www.apache.org/licenses/LICENSE-2.0>


## Kotlin (Apache License 2.0)

The app is written in **Kotlin 2.4.21** and uses the following Kotlin libraries by JetBrains:

- `org.jetbrains.kotlin:kotlin-stdlib:2.4.21`
- `org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0`

References:
- <https://kotlinlang.org/>
- <https://github.com/JetBrains/kotlin>
- <https://github.com/Kotlin/kotlinx.coroutines>
- <https://www.apache.org/licenses/LICENSE-2.0>


## iText Core for Android (AGPL-3.0)

The app uses **iText Core for Android 9.8.2** via the following modules:

- `com.itextpdf.android:kernel-android:9.8.2`
- `com.itextpdf.android:bouncy-castle-adapter-android:9.8.2`
- `com.itextpdf.android:bouncy-castle-connector-android:9.8.2`

These libraries are licensed under the **GNU Affero General Public License v3**,
or can be used under a separate commercial license purchased from iText.

References:
- <https://itextpdf.com/>
- <https://github.com/itext/itext-java>
- <https://www.gnu.org/licenses/agpl-3.0.html>


## Bouncy Castle (Bouncy Castle Licence)

iText uses **Bouncy Castle 1.87** for cryptography:

- `org.bouncycastle:bcprov-jdk15to18:1.87`
- `org.bouncycastle:bcpkix-jdk15to18:1.87`
- `org.bouncycastle:bcutil-jdk15to18:1.87`

Copyright 2000-2023 The Legion of the Bouncy Castle Inc.

The wording of this license is that of the MIT License.

References:
- <https://www.bouncycastle.org/>
- <https://www.bouncycastle.org/licence.html>


## Apache Xerces and XML Commons (Apache License 2.0)

iText uses **Apache Xerces Java 2.12.2** for XML, together with the XML
interfaces of **Apache XML Commons 1.4.01**:

- `xerces:xercesImpl:2.12.2` – Copyright 1999-2022 The Apache Software Foundation
- `xml-apis:xml-apis:1.4.01` – Copyright 1999-2009 The Apache Software Foundation

Both products include software developed at
The Apache Software Foundation (<https://www.apache.org/>). Portions of them were
originally based on software copyright 1999 IBM Corporation, 1999 Sun Microsystems,
1999 iClick, Inc. and 2000 World Wide Web Consortium.

In `xml-apis` the DOM interfaces (`org.w3c.dom`) are licensed under the
**W3C Software Notice and License** (Copyright 2004 World Wide Web Consortium),
and the SAX interfaces (`org.xml.sax`) are in the public domain.

References:
- <https://xerces.apache.org/xerces2-j/>
- <https://xerces.apache.org/xml-commons/>
- <https://www.apache.org/licenses/LICENSE-2.0>
- <https://www.w3.org/copyright/software-license-2002/>
- <http://www.saxproject.org/copying.html>


## SLF4J (MIT License)

iText writes its log messages through the **SLF4J 2.0.9** API:

- `org.slf4j:slf4j-api:2.0.9`

Copyright 2004-2022 QOS.ch Sarl (Switzerland)

References:
- <https://www.slf4j.org/>
- <https://www.slf4j.org/license.html>


## MuPDF (AGPL-3.0)

The app uses **MuPDF 1.28.7** (Java bindings with native libraries) for the
built-in PDF viewer and editor, the page thumbnails, the signature placement
and crop screens, the rendering of signed pages, the measurement of the
visible content bounds of PDF pages, the repair of damaged PDFs, and reading
the pages and making the password keys when a PDF is saved or its pages are
laid out on sheets or rearranged:

- `hu.reelee81.reepdf:mupdf-fitz:1.28.7-reepdf5` — a modified build of MuPDF
  1.28.7 made for ReePDF: the unmodified upstream source plus forty-four patches
  (modified on 2026-11-08, 2026-11-10, 2026-11-11, 2026-11-12, 2026-11-15, 2026-11-20, 2026-12-16, 2026-12-29, 2026-12-31 and 2027-01-01): the missing
  JNI binding for `PDFDocument.setPageTreeCache`, a new
  `Context.releaseFreeMemory()`, decoding JPEG 2000 images at a reduced
  resolution when they are drawn scaled down, a new `PDFDocument.clearXref()`,
  stopping the long steps of an aborted page drawing early, with small abort
  hooks added to the bundled OpenJPEG, jbig2dec and Little CMS, decoding only
  the needed area of a JPEG 2000 image when a zoomed part of it is drawn, with
  an exact area decode in the bundled OpenJPEG, the right sub-pixel position
  for vertically flipped scaled images, skipping the zero-weight samples of
  sampled functions, and removing four cases of undefined behavior (a NaN
  function input, an empty rasterizer clip, mesh shading edge values and
  pattern tile ranges converted or multiplied out of the int range), and
  remembering where inline images end so that they are not decoded again
  just to find their end, drawing the repeats of a very large pattern
  cell directly instead of through one huge tile, reading a number that is
  longer than the lexer buffer as one number, keeping the page maps when
  only the dictionary of a stream changes, extracting vertical text as
  whole columns with boxes on the glyphs, a new
  `PDFDocument.authenticatePasswordBytes()` that checks a password given as
  its exact bytes, saving a 1-bit image whose color space cannot be loaded
  instead of failing the save, copying a page that refers to an object
  the file does not have instead of dropping it, taking the last one of two
  objects with the same number when a damaged file is repaired, repairing
  without keeping every object in memory, generating the AES tables and
  reading the time of a color profile safely when several threads run,
  keeping the path, the text and the marked content that a page has begun
  apart from those of the forms, masks and pattern cells it draws, so that
  these neither move, cut nor hide what stands around them, letting nothing
  through from a layer that is switched off, repairing a file that names an
  impossible file offset, skipping a single stray token in a dictionary, two
  fixes in the shared store (threads that use it while it is emptied, and its
  size after an item is removed), making the tables of 1-bit images, the
  built-in CMaps and the built-in fonts safely when several threads run,
  reading the end of an encrypted stream whose length is wrong, ending a
  stream that has lost its end mark where its object ends, losing only the
  broken object of a damaged file, not the ones after it, not reading
  again what the buffer of a file still holds, looking for no objects in a
  PDF that is attached to a damaged file, and not believing the damaged
  index of an object stream. The build also
  contains ReePDF's own object reader (`mupdf/reader`). The patches, the
  object reader, the build script and the exact upstream commits are in the
  [`mupdf`](mupdf) folder of this repository; the built AAR, and the same
  library built for Linux for the unit tests, are published as assets of the
  GitHub release `mupdf`.

MuPDF is developed by Artifex Software, Inc. and is licensed under the
**GNU Affero General Public License v3**, or can be used under a separate
commercial license purchased from Artifex.

The native library also contains third-party components bundled by MuPDF
(FreeType, HarfBuzz, libjpeg, OpenJPEG, jbig2dec, Little CMS, MuJS, Gumbo,
Brotli, cmark-gfm and Extract), each under its own license; see the
`thirdparty` directory of the MuPDF source distribution. zlib is not bundled;
the library uses the zlib of the Android system.

References:
- <https://mupdf.com/>
- <https://github.com/ArtifexSoftware/mupdf>
- <https://artifex.com/licensing>
- <https://www.gnu.org/licenses/agpl-3.0.html>


## Roboto (SIL Open Font License 1.1)

The app shows its texts in **Roboto 3.009** and bundles nine weights of it, from
Thin to Black (`viewer/src/androidMain/res/font`). When text is typed on a page
in the PDF editor, the saved PDF embeds the characters used, in the weights used.

- Roboto – Copyright 2011 The Roboto Project Authors

The font is licensed under the **SIL Open Font License, Version 1.1**. The
license does not extend to documents made with the font.

References:
- <https://github.com/googlefonts/roboto-classic>
- <https://openfontlicense.org>


## Core library desugaring (OpenJDK / GPLv2 with Classpath Exception)

- `com.android.tools:desugar_jdk_libs_nio:2.1.5`

This is a Google‑provided subset of OpenJDK libraries that enables
`java.nio` and other newer JDK APIs on older Android API levels.

The project itself is hosted by Google and combines code under
**GPLv2 with the Classpath Exception** from OpenJDK with Google’s
build tooling.

References:
- <https://github.com/google/desugar_jdk_libs>


## Test libraries

These are used only in unit tests:

- `junit:junit:4.13.2` – Eclipse Public License 1.0  
  <https://junit.org/junit4/>

- `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0` – Apache License 2.0


---

This file is provided for convenience only and is not a legal document.  
If you use or redistribute this project, you are responsible for verifying
the current licenses of all dependencies involved.
