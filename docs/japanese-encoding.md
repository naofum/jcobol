# Japanese Text and Encoding

This document defines how JCOBOL handles Japanese text, character encodings, and national
(`PIC N`) fields. It describes the current implementation, including its limitations.

JCOBOL is a COBOL-85 subset. The rules below are the project's implementation-defined
behavior; they are not a claim of complete COBOL or vendor compatibility.

## Encoding profiles

| Profile | Selection | `PIC X` data | `PIC N` data |
|---|---|---|---|
| Modern | default | UTF-8 | UTF-16BE, 2 bytes per UTF-16 code unit |
| Legacy | `--legacy` or `encoding = "CP932"` | CP932 (`windows-31j`) | CP932, one character per 2-byte slot |

The Gradle `encoding` property accepts `UTF-8` or `CP932` (also `MS932`, `windows-31j`);
other values fail the build.

Both profiles read COBOL source as UTF-8. The legacy profile changes runtime data items and
line-sequential file text, not the source encoding. `OCCURS` tables use the same charset and
national codec as scalar fields. Group moves and raw byte transfers copy bytes without
transcoding.

## Source files

- Source and copybook files must be UTF-8. A UTF-8 BOM is ignored.
- Invalid UTF-8 is rejected by the compiler.
- CP932 source must be converted before compilation:

  ```bash
  jcobol migrate --from MS932 --to UTF-8 path/to/source.cob
  ```

- Fixed-format columns are counted by display width: full-width characters count as two
  columns. Combining marks, format characters, and control characters count as zero.
- Diagnostic columns are UTF-16 offsets within the normalized source line, not fixed-format
  display columns.

## `PIC X(n)` — alphanumeric

`PIC X(n)` occupies exactly **n bytes**, not n characters.

| Value | Field | Stored result |
|---|---|---|
| `ABC` | `PIC X(5)` | `ABC` + 2 spaces |
| `あいう` (UTF-8) | `PIC X(3)` | `あ` (3 bytes) |
| `あいう` (UTF-8) | `PIC X(6)` | `あい` (6 bytes) |
| `あいう` (UTF-8) | `PIC X(9)` | `あいう` (9 bytes) |
| `あいう` (CP932) | `PIC X(3)` | `あ` + one space (the second character does not fit) |

Rules:

- Writes truncate at a character boundary and pad the rest with spaces (`0x20`). A multi-byte
  character is never split.
- A character that cannot be encoded in the selected charset is a
  [character conversion error](#character-conversion-errors). For example, an emoji cannot be
  stored in a CP932 `PIC X` field.
- `JUSTIFIED RIGHT` takes the rightmost characters that fit and pads on the left.
- Reads decode the field bytes with the selected charset. Malformed external data may produce
  U+FFFD replacement characters. Writing U+FFFD back stores `0xFF`, so `HIGH-VALUE` bytes
  survive a decode/encode round trip.
- An alphanumeric-to-alphanumeric `MOVE` between items with the same charset copies bytes when
  the source fits, so undecodable bytes are preserved unchanged.
- Reference modification is **byte-based**: `WS-X(2:3)` selects bytes 2-4. It can start or end
  in the middle of a UTF-8 character. Use character-aligned positions when the field contains
  Japanese text.
- `LENGTH OF` and `BYTE-LENGTH` return the byte length `n`. `FUNCTION LENGTH` returns the
  number of UTF-16 code units in the decoded value, which can be smaller.

## `PIC N(n)` — national

`PIC N(n)` occupies exactly **2n bytes** and holds **n UTF-16 code units**.

### Modern profile (UTF-16BE)

- Each code unit is stored big-endian.
- A normal Japanese BMP character (kanji, kana, full-width symbol) is one code unit.
- A supplementary character (emoji, rare kanji outside the BMP) is a surrogate pair and uses
  two code units.
- `PIC N(3)` can hold three Japanese BMP characters, or one supplementary character plus one
  BMP character.
- `PIC N(1)` cannot hold a supplementary character.

### Legacy profile (CP932)

- One character occupies a two-byte slot. A single-byte CP932 character is padded with a space.
- Supplementary characters are rejected.
- The exact padding convention for real legacy files is still project-defined; validate it
  against your data before relying on it.
- When decoding, a slot containing two packed single-byte characters can produce two
  characters. This is an external-data compatibility case, not the normal encoding produced by
  JCOBOL.

### Truncation and padding

- Writes truncate at a code-point boundary and pad the remaining code units with spaces.
- A surrogate pair is never split. If the next character does not fit, it is omitted and the
  remaining units are spaces.
- `JUSTIFIED RIGHT` takes the longest suffix that fits, without splitting a surrogate pair,
  and pads on the left.
- Unpaired UTF-16 surrogates are a [character conversion error](#character-conversion-errors).
- `setBytes()` and `READ INTO` into an elementary national field pad with national spaces
  (`00 20` in UTF-16BE, `20 20` in CP932), not with raw `0x20` bytes.
- `getString()` returns trailing padding spaces. `FUNCTION LENGTH` therefore includes them.

### Reference modification

National reference modification is **2-byte code-unit based**. For UTF-16BE fields, a
reference modification that would start or end inside a surrogate pair raises an error rather
than returning a broken half-character.

## Combining characters and grapheme clusters

JCOBOL does **not** perform Unicode normalization (NFC/NFD) or grapheme-cluster segmentation.

- `か` + U+3099 (combining dakuten) is two code points and two UTF-16 code units.
- `PIC N(2)` can hold it; `PIC N(1)` cannot.
- `PIC X(3)` UTF-8 holds only `か`; `PIC X(6)` holds both.
- `IS ALPHABETIC` tests each code point, so a combining mark may make the value fail.
- ZWJ emoji, variation selectors, skin-tone modifiers, and flags are multiple code points.
  They are not treated as one character, and `PIC N(n)` capacity is consumed by their code
  units.
- `FUNCTION LENGTH` counts UTF-16 code units, not grapheme clusters.
- `FUNCTION REVERSE` preserves surrogate pairs but reverses the order of combining marks.
- `FUNCTION UPPER-CASE` / `LOWER-CASE` use Java case mapping and do not normalize.

## String operations

`STRING` fills its receiving item in the item's own unit: **bytes** for an alphanumeric
receiving item and **UTF-16 code units** for a national one. The `POINTER` value uses the same
unit. A character is copied only when all of its bytes or code units fit; otherwise the
statement stops and `ON OVERFLOW` applies.

| Statement | Result |
|---|---|
| `STRING "あいう" INTO X(6) POINTER P` (UTF-8, P = 1) | `あい`, P = 7, overflow |
| `STRING "😀😀" INTO N(3)` | `😀` + space, overflow |

When `STRING` overwrites half of an existing surrogate pair in a national item, the other half
becomes a space so the positions of later characters do not move.

`UNSTRING`, `INSPECT`, `TRANSFORM`, and their pointers/counters work on the decoded text, so
they use UTF-16 code units of the sending item:

- `UNSTRING ... DELIMITED BY` moves each piece with normal `MOVE` truncation, so an
  alphanumeric receiving item keeps only the characters that fit in its bytes.
- `UNSTRING` without `DELIMITED BY` fills an alphanumeric receiving item with as many whole
  characters as fit in its bytes, then continues with the next character.
- `UNSTRING ... COUNT IN` and `POINTER` count code units of the sending item.
- `INSPECT ... TALLYING ... FOR CHARACTERS` counts code units.
- `FILL` truncates at a code-point boundary.
- `HEX-OF` and `HEX-TO-CHAR` currently use UTF-8 bytes regardless of the selected data
  profile. This is a known limitation for legacy CP932 data.
- `NATIONAL-OF` and `DISPLAY-OF` pass the character value through; the target field's
  encoding determines the stored bytes.

## Character conversion errors

A character conversion error occurs when a value cannot be stored in a data item: the character
is not representable in the item's charset (for example an emoji in CP932), or the value has an
unpaired UTF-16 surrogate. The receiving item is not changed. Where COBOL has a condition for
it, the error is reported as that condition:

| Context | Condition |
|---|---|
| `EXEC SQL` fetching into a host variable (`SELECT ... INTO`, `FETCH`) | SQLCODE `-330` (Oracle dialect: `-12704`), SQLSTATE `22021`. `WHENEVER SQLERROR` applies. |
| `EXEC CICS GET CONTAINER`, `WEB READ HTTPHEADER` | `RESP` = `CODEPAGEERR` (125). `HANDLE CONDITION` / `DFHRESP(CODEPAGEERR)` apply. |
| `MOVE`, `STRING`, `ACCEPT`, other statements | No COBOL condition exists; the run unit ends with `CharacterConversionException`. |

Numeric `DISPLAY` items are stored in US-ASCII. A non-ASCII character moved into one is replaced
by `?` (and the item is then not valid numeric data) rather than raising an error.

## File input/output

### Fixed-length sequential, relative, and indexed files

- Records are raw bytes. `RECORD CONTAINS n CHARACTERS` is a byte length.
- Field views decode their bytes with the selected charset.
- A record or field boundary that cuts a multi-byte character produces replacement characters
  or an error, depending on the path. Producing data through JCOBOL avoids cutting characters
  in `PIC X` and `PIC N` writes.
- Fixed-record padding uses `0x20` bytes. National fields need their own national padding;
  use complete records or `setBytes()` when constructing records directly.
- Relative and indexed keys are raw bytes and are compared bytewise. Japanese key order is
  therefore the UTF-8/CP932/UTF-16BE byte order, not a Japanese dictionary order.

### Line-sequential files

- Records are written as their bytes in the item charset, without trailing spaces, followed by
  the platform line separator. No transcoding happens, so undecodable bytes are written
  unchanged and an unmappable character cannot occur on write.
- Reading splits the file at `\n` (a preceding `\r` is removed) and keeps each line's bytes.
  A line longer than the record is decoded and truncated at a character boundary.
- `WRITE ... ADVANCING` on a fixed-length file uses `\n`; line-sequential files use the platform
  line separator. Normalize line endings when exchanging files between platforms.

## Terminal input/output

- `DISPLAY` writes UTF-8 to the runtime's standard output.
- `ACCEPT` reads UTF-8 input lines until the receiving item is full, counting bytes for
  `PIC X` and code units for `PIC N`. A character is taken only when it fits completely; the
  rest of the last line read is discarded. A short line therefore continues with the next line.
  A UTF-8 BOM at the start of standard input is ignored.
- On Windows, a CP932 console may display UTF-8 output incorrectly. Use a UTF-8 console or
  redirect output to a file.
- The terminal charset is currently fixed to UTF-8; it is not selected by the data profile.

## SQL and CICS

- `EXEC SQL` passes character values through JDBC. The database and JDBC driver determine the
  database character set. JCOBOL does not add `NCHAR`/`NVARCHAR` conversion. A fetched value
  that cannot be stored in its host variable sets SQLCODE `-330` / SQLSTATE `22021`.
- CICS JSON requests and responses are UTF-8.
- CICS containers are converted through `CobolField.getString()` / `setString()`, so the
  field's data profile applies. A value that cannot be stored raises `CODEPAGEERR`.
- `COMMAREA` is a raw byte area. The JSON container view currently decodes it as UTF-8, so
  CP932 `COMMAREA` data is not interchangeable with the UTF-8 view.
- CICS session state uses Java's modified UTF-8 (`writeUTF`), not the data profile.

## Collating sequences

- The default in-memory comparison is Java `String.compareTo`, i.e. UTF-16 code-unit order.
- `PROGRAM COLLATING SEQUENCE` supports BMP characters listed in an `ALPHABET` clause.
  Supplementary characters are split into surrogate code units.
- `SORT` and indexed files compare raw key bytes; `IF`, `SEARCH`, `MAX`, and `MIN` use
  `CobolCollating`. These orders are not guaranteed to match for Japanese keys.
- There is no built-in JIS X 0208, kana, or Japanese dictionary collation.

## Display width

`CharacterWidth` is an approximation used for fixed-format columns and diagnostics:

- Full-width CJK characters and emoji count as two columns.
- Non-spacing combining marks, enclosing marks, format characters, and controls count as
  zero.
- Grapheme clusters are not segmented; a ZWJ family emoji is counted per code point.
- Text listings and cross-references that use fixed-width formatting may misalign when field
  names or source text contain full-width characters.

## Known limitations

- No Unicode normalization.
- No grapheme-cluster semantics for length, truncation, or comparison.
- `PIC N(n)` counts UTF-16 code units, not Unicode scalar values or user-perceived characters.
- Supplementary characters are supported in modern UTF-16BE `PIC N` but not in legacy CP932
  `PIC N`.
- Source is UTF-8 only; CP932 source requires migration.
- Terminal I/O is UTF-8 only.
- Japanese collating order is not implemented.
- `HEX-OF` / `HEX-TO-CHAR` are UTF-8 based.
