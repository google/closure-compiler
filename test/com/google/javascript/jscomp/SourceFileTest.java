/*
 * Copyright 2007 The Closure Compiler Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.javascript.jscomp;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.extensions.proto.ProtoTruth.assertThat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_16;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.Iterables;
import com.google.common.io.MoreFiles;
import com.google.javascript.jscomp.serialization.SourceFileProto;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.StaticSourceFile.SourceKind;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class SourceFileTest {

  @Rule public TemporaryFolder folder = new TemporaryFolder();

  @Test
  public void testSourceKind() {
    SourceFile sf1 = SourceFile.fromCode("test1.js", "1");
    assertThat(sf1.isStrong()).isTrue();
    assertThat(sf1.isWeak()).isFalse();
    assertThat(sf1.isExtern()).isFalse();

    sf1.setKind(SourceKind.WEAK);
    assertThat(sf1.isStrong()).isFalse();
    assertThat(sf1.isWeak()).isTrue();
    assertThat(sf1.isExtern()).isFalse();

    SourceFile sf2 = SourceFile.fromCode("test2.js", "2", SourceKind.WEAK);
    assertThat(sf2.isStrong()).isFalse();
    assertThat(sf2.isWeak()).isTrue();
    assertThat(sf2.isExtern()).isFalse();

    sf2.setKind(SourceKind.EXTERN);
    assertThat(sf2.isStrong()).isFalse();
    assertThat(sf2.isWeak()).isFalse();
    assertThat(sf2.isExtern()).isTrue();
  }

  @Test
  public void testLineOffset() {
    testLineOffsetHelper((code) -> SourceFile.fromCode("test.js", code));
  }

  private void testLineOffsetHelper(Function<String, SourceFile> factory) {
    SourceFile f0 = factory.apply("");
    assertThat(f0.getLineOfOffset(0)).isEqualTo(1);
    assertThat(f0.getColumnOfOffset(0)).isEqualTo(0);
    assertThat(f0.getLineOfOffset(10)).isEqualTo(1);
    assertThat(f0.getColumnOfOffset(10)).isEqualTo(10);
    assertThat(f0.getNumBytes()).isEqualTo(0);
    assertThat(f0.getNumLines()).isEqualTo(1);

    SourceFile f1 = factory.apply("'1';\n'2';\n'3'\n");
    assertThat(f1.getLineOffset(1)).isEqualTo(0);
    assertThat(f1.getLineOffset(2)).isEqualTo(5);
    assertThat(f1.getLineOffset(3)).isEqualTo(10);
    assertThat(f1.getNumBytes()).isEqualTo(14);
    assertThat(f1.getNumLines()).isEqualTo(4);

    SourceFile f2 = factory.apply("'100';\n'200;'\n'300'\n");
    assertThat(f2.getLineOffset(1)).isEqualTo(0);
    assertThat(f2.getLineOffset(2)).isEqualTo(7);
    assertThat(f2.getLineOffset(3)).isEqualTo(14);
    assertThat(f2.getNumBytes()).isEqualTo(20);
    assertThat(f2.getNumLines()).isEqualTo(4);

    String longLine = stringOfLength(300);
    SourceFile f3 = factory.apply(longLine + "\n" + longLine + "\n" + longLine + "\n");
    assertThat(f3.getLineOffset(1)).isEqualTo(0);
    assertThat(f3.getLineOffset(2)).isEqualTo(301);
    assertThat(f3.getLineOffset(3)).isEqualTo(602);

    assertThat(f3.getLineOfOffset(0)).isEqualTo(1);
    assertThat(f3.getLineOfOffset(300)).isEqualTo(1);
    assertThat(f3.getLineOfOffset(301)).isEqualTo(2);
    assertThat(f3.getLineOfOffset(601)).isEqualTo(2);
    assertThat(f3.getLineOfOffset(602)).isEqualTo(3);
    assertThat(f3.getLineOfOffset(902)).isEqualTo(3);
    assertThat(f3.getLineOfOffset(903)).isEqualTo(4);

    assertThat(f3.getNumBytes()).isEqualTo(903);
    assertThat(f3.getNumLines()).isEqualTo(4);

    assertThrows(IllegalArgumentException.class, () -> f3.getLineOfOffset(-1));
    assertThrows(IllegalArgumentException.class, () -> f3.getColumnOfOffset(-1));

    SourceFile startsWithNewline = factory.apply("\n'a'\n'b'");
    assertThat(startsWithNewline.getLineOffset(1)).isEqualTo(0);
    assertThat(startsWithNewline.getLineOffset(2)).isEqualTo(1);
    assertThat(startsWithNewline.getLineOffset(3)).isEqualTo(5);
    assertThat(startsWithNewline.getNumBytes()).isEqualTo(8);
    assertThat(startsWithNewline.getNumLines()).isEqualTo(3);

    SourceFile fCr = factory.apply("'1';\r'2';\r'3'\r");
    assertThat(fCr.getLineOffset(1)).isEqualTo(0);
    assertThat(fCr.getLineOffset(2)).isEqualTo(5);
    assertThat(fCr.getLineOffset(3)).isEqualTo(10);
    assertThat(fCr.getNumBytes()).isEqualTo(14);
    assertThat(fCr.getNumLines()).isEqualTo(4);
    assertThat(fCr.getLine(1)).isEqualTo("'1';");
    assertThat(fCr.getLine(2)).isEqualTo("'2';");
    assertThat(fCr.getLine(3)).isEqualTo("'3'");

    SourceFile fLs = factory.apply("'1';\u2028'2';\u2028'3'\u2028");
    assertThat(fLs.getLineOffset(1)).isEqualTo(0);
    assertThat(fLs.getLineOffset(2)).isEqualTo(5);
    assertThat(fLs.getLineOffset(3)).isEqualTo(10);
    assertThat(fLs.getNumBytes()).isEqualTo(14);
    assertThat(fLs.getNumLines()).isEqualTo(4);
    assertThat(fLs.getLine(1)).isEqualTo("'1';");
    assertThat(fLs.getLine(2)).isEqualTo("'2';");
    assertThat(fLs.getLine(3)).isEqualTo("'3'");

    SourceFile fPs = factory.apply("'1';\u2029'2';\u2029'3'\u2029");
    assertThat(fPs.getLineOffset(1)).isEqualTo(0);
    assertThat(fPs.getLineOffset(2)).isEqualTo(5);
    assertThat(fPs.getLineOffset(3)).isEqualTo(10);
    assertThat(fPs.getNumBytes()).isEqualTo(14);
    assertThat(fPs.getNumLines()).isEqualTo(4);
    assertThat(fPs.getLine(1)).isEqualTo("'1';");
    assertThat(fPs.getLine(2)).isEqualTo("'2';");
    assertThat(fPs.getLine(3)).isEqualTo("'3'");

    SourceFile fCrLf = factory.apply("'1';\r\n'2';\r\n'3'\r\n");
    assertThat(fCrLf.getLineOffset(1)).isEqualTo(0);
    assertThat(fCrLf.getLineOffset(2)).isEqualTo(6);
    assertThat(fCrLf.getLineOffset(3)).isEqualTo(12);
    assertThat(fCrLf.getNumBytes()).isEqualTo(17);
    assertThat(fCrLf.getNumLines()).isEqualTo(4);
    assertThat(fCrLf.getLine(1)).isEqualTo("'1';");
    assertThat(fCrLf.getLine(2)).isEqualTo("'2';");
    assertThat(fCrLf.getLine(3)).isEqualTo("'3'");

    SourceFile fMixed = factory.apply("'1';\r\n'2';\r'3'\u2028'4'\u2029'5'\n");
    assertThat(fMixed.getLineOffset(1)).isEqualTo(0);
    assertThat(fMixed.getLineOffset(2)).isEqualTo(6);
    assertThat(fMixed.getLineOffset(3)).isEqualTo(11);
    assertThat(fMixed.getLineOffset(4)).isEqualTo(15);
    assertThat(fMixed.getLineOffset(5)).isEqualTo(19);
    assertThat(fMixed.getNumLines()).isEqualTo(6);
    assertThat(fMixed.getLine(1)).isEqualTo("'1';");
    assertThat(fMixed.getLine(2)).isEqualTo("'2';");
    assertThat(fMixed.getLine(3)).isEqualTo("'3'");
    assertThat(fMixed.getLine(4)).isEqualTo("'4'");
    assertThat(fMixed.getLine(5)).isEqualTo("'5'");
    assertThat(fMixed.getLine(6)).isNull();

    assertThat(fMixed.getLineOfOffset(0)).isEqualTo(1);
    assertThat(fMixed.getColumnOfOffset(0)).isEqualTo(0);
    assertThat(fMixed.getLineOfOffset(5)).isEqualTo(1);
    assertThat(fMixed.getColumnOfOffset(5)).isEqualTo(5);
    assertThat(fMixed.getLineOfOffset(6)).isEqualTo(2);
    assertThat(fMixed.getColumnOfOffset(6)).isEqualTo(0);
    assertThat(fMixed.getLineOfOffset(11)).isEqualTo(3);
    assertThat(fMixed.getColumnOfOffset(11)).isEqualTo(0);
    assertThat(fMixed.getLineOfOffset(15)).isEqualTo(4);
    assertThat(fMixed.getColumnOfOffset(15)).isEqualTo(0);
    assertThat(fMixed.getLineOfOffset(19)).isEqualTo(5);
    assertThat(fMixed.getColumnOfOffset(19)).isEqualTo(0);
    assertThat(fMixed.getLineOfOffset(23)).isEqualTo(6);
    assertThat(fMixed.getColumnOfOffset(23)).isEqualTo(0);
  }

  @Test
  public void testCachingFile() throws IOException {
    // Setup environment.
    String expectedContent = "// content content content";
    String newExpectedContent = "// new content new content new content";

    Path jsPath = folder.newFile("test.js").toPath();
    MoreFiles.asCharSink(jsPath, UTF_8).write(expectedContent);
    SourceFile sourceFile = SourceFile.fromPath(jsPath, UTF_8);

    // Verify initial state.
    assertThat(sourceFile.getCode()).isEqualTo(expectedContent);

    // Perform a change.
    MoreFiles.asCharSink(jsPath, UTF_8).write(newExpectedContent);
    sourceFile.clearCachedSource();

    // Verify final state.
    assertThat(sourceFile.getCode()).isEqualTo(newExpectedContent);
  }

  @Test
  public void testCachingZipFile() throws IOException {
    // Setup environment.
    String expectedContent = "// content content content";
    String newExpectedContent = "// new content new content new content";
    Path jsZipFile = folder.newFile("test.js.zip").toPath();
    createZipWithContent(jsZipFile, expectedContent);
    SourceFile zipSourceFile =
        SourceFile.builder()
            .withZipEntryPath(jsZipFile.toAbsolutePath().toString(), "foo.js")
            .build();

    // Verify initial state.
    assertThat(zipSourceFile.getCode()).isEqualTo(expectedContent);

    // Perform a change.
    createZipWithContent(jsZipFile, newExpectedContent);
    // Verify cache is consistent unless cleared.
    assertThat(zipSourceFile.getCode()).isEqualTo(expectedContent);
    zipSourceFile.clearCachedSource();

    // Verify final state.
    assertThat(zipSourceFile.getCode()).isEqualTo(newExpectedContent);
  }

  @Test
  public void testSourceFileResolvesZipEntries() throws IOException {
    // Setup environment.
    String expectedContent = "// <program goes here>";
    Path jsZipPath = folder.newFile("test.js.zip").toPath();
    createZipWithContent(jsZipPath, expectedContent);

    // Test SourceFile#fromZipEntry(String, String, String, Charset, SourceKind)
    SourceFile sourceFileFromZipEntry =
        SourceFile.builder()
            .withKind(SourceKind.WEAK)
            .withZipEntryPath(jsZipPath.toAbsolutePath().toString(), "foo.js")
            .build();
    assertThat(sourceFileFromZipEntry.getCode()).isEqualTo(expectedContent);
    assertThat(sourceFileFromZipEntry.getKind()).isEqualTo(SourceKind.WEAK);

    // Test SourceFile#fromZipEntry(String, String, String, Charset)
    SourceFile sourceFileFromZipEntryDefaultKind =
        SourceFile.builder()
            .withZipEntryPath(jsZipPath.toAbsolutePath().toString(), "foo.js")
            .build();

    assertThat(sourceFileFromZipEntryDefaultKind.getCode()).isEqualTo(expectedContent);
    assertThat(sourceFileFromZipEntryDefaultKind.getKind()).isEqualTo(SourceKind.STRONG);

    // Test SourceFile#fromFile(String)
    SourceFile sourceFileFromFileString = SourceFile.fromFile(jsZipPath + "!/foo.js", UTF_8);
    assertThat(sourceFileFromFileString.getCode()).isEqualTo(expectedContent);

    // Test SourceFile#fromFile(String, Charset)
    SourceFile sourceFileFromFileStringCharset = SourceFile.fromFile(jsZipPath + "!/foo.js", UTF_8);
    assertThat(sourceFileFromFileStringCharset.getCode()).isEqualTo(expectedContent);

    // Test SourceFile#fromPath(Path, Charset)
    Path zipEntryPath = Path.of(jsZipPath + "!/foo.js");
    SourceFile sourceFileFromPathCharset = SourceFile.fromPath(zipEntryPath, UTF_8);
    assertThat(sourceFileFromPathCharset.getCode()).isEqualTo(expectedContent);
  }

  @Test
  public void testSourceFileFromZipFile() throws IOException {
    // Setup environment.
    String expectedContent = "// <program goes here>";
    Path jsZipPath = folder.newFile("test.js.zip").toPath();
    createZipWithContent(jsZipPath, "// <program goes here>");

    List<SourceFile> sourceFiles = SourceFile.fromZipFile(jsZipPath.toString(), UTF_8);
    assertThat(sourceFiles).hasSize(1);

    SourceFile sourceFile = Iterables.getOnlyElement(sourceFiles);
    assertThat(sourceFile.getName()).isEqualTo(jsZipPath + "!/foo.js");
    assertThat(sourceFile.getCode()).isEqualTo(expectedContent);
  }

  @Test
  public void testSourceFileFromZipFileIgnoresNonJsEntries() throws IOException {
    String expectedContent = "// <program goes here>";
    Path jsZipPath = folder.newFile("mixed.js.zip").toPath();
    try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(jsZipPath.toFile()))) {
      zos.putNextEntry(new ZipEntry("dir/"));
      zos.closeEntry();
      zos.putNextEntry(new ZipEntry("README.txt"));
      zos.write("not js".getBytes(UTF_8));
      zos.closeEntry();
      zos.putNextEntry(new ZipEntry("dir/foo.js"));
      zos.write(expectedContent.getBytes(UTF_8));
      zos.closeEntry();
    }

    List<SourceFile> sourceFiles = SourceFile.fromZipFile(jsZipPath.toString(), UTF_8);
    SourceFile sourceFile = Iterables.getOnlyElement(sourceFiles);
    assertThat(sourceFile.getName()).isEqualTo(jsZipPath + "!/dir/foo.js");
    assertThat(sourceFile.getCode()).isEqualTo(expectedContent);
  }

  @Test
  public void testSourceFileFromZipFileRejectsCorruptArchives() throws IOException {
    Path truncatedZip = folder.newFile("truncated.js.zip").toPath();
    Files.write(truncatedZip, new byte[] {'P', 'K', 0x03, 0x04, 'c', 'o', 'r', 'r', 'u', 'p', 't'});
    assertThrows(ZipException.class, () -> SourceFile.fromZipFile(truncatedZip.toString(), UTF_8));

    Path nonZip = folder.newFile("not_a_zip.js.zip").toPath();
    Files.writeString(nonZip, "not a zip file", UTF_8);
    assertThrows(ZipException.class, () -> SourceFile.fromZipFile(nonZip.toString(), UTF_8));

    Path emptyFile = folder.newFile("empty_bytes.js.zip").toPath();
    assertThrows(ZipException.class, () -> SourceFile.fromZipFile(emptyFile.toString(), UTF_8));

    Path validEmptyZip = folder.newFile("valid_empty.js.zip").toPath();
    try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(validEmptyZip.toFile()))) {
      // Valid empty archive with central directory and EOCD record.
    }
    assertThat(SourceFile.fromZipFile(validEmptyZip.toString(), UTF_8)).isEmpty();
  }

  @Test
  public void testSourceFileFromZipInput() throws IOException {
    // Setup environment.
    String expectedContent = "// <program goes here>";
    Path jsZipPath = folder.newFile("test.js.zip").toPath();
    createZipWithContent(jsZipPath, "// <program goes here>");

    List<SourceFile> sourceFiles =
        SourceFile.fromZipInput(
            jsZipPath.toString(), new FileInputStream(jsZipPath.toFile()), UTF_8);
    assertThat(sourceFiles).hasSize(1);

    SourceFile sourceFile = Iterables.getOnlyElement(sourceFiles);
    assertThat(sourceFile.getName()).isEqualTo(jsZipPath + "!/foo.js");
    assertThat(sourceFile.getCode()).isEqualTo(expectedContent);
  }

  @Test
  public void testSourceFileFromZipInputRejectsCorruptArchives() throws IOException {
    // Parity with testSourceFileFromZipFileRejectsCorruptArchives: empty,
    // non-ZIP, and truncated inputs must fail fast with ZipException instead of
    // silently returning an empty or partial list.
    assertThrows(
        ZipException.class,
        () -> SourceFile.fromZipInput("dummy.zip", new ByteArrayInputStream(new byte[0]), UTF_8));

    assertThrows(
        ZipException.class,
        () ->
            SourceFile.fromZipInput(
                "dummy.zip", new ByteArrayInputStream("not a zip file".getBytes(UTF_8)), UTF_8));

    byte[] validZip = zipBytesWithContent("// <program goes here>");
    byte[] truncatedZip = new byte[validZip.length / 2];
    System.arraycopy(validZip, 0, truncatedZip, 0, truncatedZip.length);
    assertThrows(
        ZipException.class,
        () -> SourceFile.fromZipInput("dummy.zip", new ByteArrayInputStream(truncatedZip), UTF_8));

    // A valid empty archive (EOCD record only) is not corrupt: no entries.
    ByteArrayOutputStream emptyZip = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(emptyZip)) {
      // Valid empty archive with central directory and EOCD record.
    }
    assertThat(
            SourceFile.fromZipInput(
                "dummy.zip", new ByteArrayInputStream(emptyZip.toByteArray()), UTF_8))
        .isEmpty();
  }

  @Test
  public void testSourceFileFromZipInputUsesStreamContents() throws IOException {
    // The returned SourceFiles must carry the stream's bytes, not lazily re-read
    // zipName from disk: here zipName does not exist on disk at all.
    String expectedContent = "// <program goes here>";
    List<SourceFile> sourceFiles =
        SourceFile.fromZipInput(
            "/nonexistent/dummy.zip",
            new ByteArrayInputStream(zipBytesWithContent(expectedContent)),
            UTF_8);

    SourceFile sourceFile = Iterables.getOnlyElement(sourceFiles);
    assertThat(sourceFile.getName()).isEqualTo("/nonexistent/dummy.zip!/foo.js");
    assertThat(sourceFile.getCode()).isEqualTo(expectedContent);
  }

  private static byte[] zipBytesWithContent(String content) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(bytes)) {
      zos.putNextEntry(new ZipEntry("foo.js"));
      zos.write(content.getBytes(UTF_8));
      zos.closeEntry();
    }
    return bytes.toByteArray();
  }

  @Test
  public void testStubSourceFile_created_crashesOnGetCode() {
    String fileName = "file.js";
    SourceFile stubSourceFile = SourceFile.stubSourceFile(fileName, SourceKind.WEAK);
    assertThat(stubSourceFile.getName()).isEqualTo(fileName);
    assertThat(stubSourceFile.getKind()).isEqualTo(SourceKind.WEAK);
    assertThrows(UnsupportedOperationException.class, stubSourceFile::getCode);
  }

  private static void createZipWithContent(Path zipFile, String content) throws IOException {
    Instant lastModified = Instant.now();
    if (zipFile.toFile().exists()) {
      // Ensure that file modified date is updated, otherwise could cause flakiness (b/123962282).
      lastModified = Files.getLastModifiedTime(zipFile).toInstant().plusSeconds(1);
      zipFile.toFile().delete();
    }

    zipFile.toFile().createNewFile();
    try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile.toFile()))) {
      zos.putNextEntry(new ZipEntry("foo.js"));
      zos.write(content.getBytes(UTF_8));
      zos.closeEntry();
    }
    Files.setLastModifiedTime(zipFile, FileTime.from(lastModified));
  }

  @Test
  public void testDiskFile() throws IOException {
    String expectedContent = "var c;";

    Path tempFile = folder.newFile("test.js").toPath();
    MoreFiles.asCharSink(tempFile, UTF_8).write(expectedContent);

    SourceFile newFile = SourceFile.fromFile(tempFile.toString());
    String actualContent;

    actualContent = newFile.getLine(1);
    assertThat(actualContent).isEqualTo(expectedContent);

    newFile.clearCachedSource();

    assertThat(newFile.hasSourceInMemory()).isFalse();
    actualContent = newFile.getLine(1);
    assertThat(actualContent).isEqualTo(expectedContent);
  }

  @Test
  public void testDiskFileWithOriginalPath() throws IOException {
    String expectedContent = "var c;";

    Path tempFile = folder.newFile("test.js").toPath();
    MoreFiles.asCharSink(tempFile, UTF_8).write(expectedContent);

    SourceFile newFile =
        SourceFile.builder()
            .withOriginalPath("original_test.js")
            .withPath(tempFile.toString())
            .build();
    String actualContent;

    actualContent = newFile.getLine(1);
    assertThat(actualContent).isEqualTo(expectedContent);

    newFile.clearCachedSource();

    assertThat(newFile.hasSourceInMemory()).isFalse();
    actualContent = newFile.getLine(1);
    assertThat(actualContent).isEqualTo(expectedContent);

    assertThat(newFile.getName()).isEqualTo("original_test.js");
  }

  @Test
  public void testGetLines() {
    SourceFile sourceFile =
        SourceFile.fromCode("file.js", "const a = 0;\nconst b = 1;\nconst c = 2;");

    assertThat(sourceFile.getLines(1, 1).getSourceExcerpt()).isEqualTo("const a = 0;");
    assertThat(sourceFile.getLines(2, 1).getSourceExcerpt()).isEqualTo("const b = 1;");
    assertThat(sourceFile.getLines(3, 1).getSourceExcerpt()).isEqualTo("const c = 2;");

    assertThat(sourceFile.getLines(1, "const a = 0;\n".length()).getSourceExcerpt())
        .isEqualTo("const a = 0;");
    assertThat(sourceFile.getLines(1, "const a = 0;\nconst b".length()).getSourceExcerpt())
        .isEqualTo("const a = 0;\nconst b = 1;");
    assertThat(sourceFile.getLines(2, "const b = 1;\nconst c".length()).getSourceExcerpt())
        .isEqualTo("const b = 1;\nconst c = 2;");

    assertThat(sourceFile.getLines(3, "const c = 2;".length()).getSourceExcerpt())
        .isEqualTo("const c = 2;");
  }

  @Test
  public void testGetLines_invalidLengths() {
    SourceFile sourceFile =
        SourceFile.fromCode("file.js", "const a = 0;\nconst b = 1;\nconst c = 2;");

    assertThat(sourceFile.getLines(0, -3).getSourceExcerpt()).isEqualTo("const a = 0;");
    assertThat(sourceFile.getLines(0, 0).getSourceExcerpt()).isEqualTo("const a = 0;");
    assertThat(sourceFile.getLines(1, 100000).getSourceExcerpt())
        .isEqualTo("const a = 0;\nconst b = 1;\nconst c = 2;");
    assertThat(sourceFile.getLines(2, 10000).getSourceExcerpt())
        .isEqualTo("const b = 1;\nconst c = 2;");
    assertThat(sourceFile.getLines(3, 10000).getSourceExcerpt()).isEqualTo("const c = 2;");
  }

  @Test
  public void testGetLines_whenFileEndsWithNewline() {
    SourceFile sourceFile =
        SourceFile.fromCode("file.js", "const a = 0;\nconst b = 1;\nconst c = 2;\n");

    assertThat(sourceFile.getLines(1, 100000).getSourceExcerpt())
        .isEqualTo("const a = 0;\nconst b = 1;\nconst c = 2;");
    assertThat(sourceFile.getLines(2, 10000).getSourceExcerpt())
        .isEqualTo("const b = 1;\nconst c = 2;");
    assertThat(sourceFile.getLines(3, 1).getSourceExcerpt()).isEqualTo("const c = 2;");
    assertThat(sourceFile.getLines(4, 1).getSourceExcerpt()).isEmpty();
  }

  @Test
  public void testGetLines_invalidLineNumbers() {
    SourceFile sourceFile =
        SourceFile.fromCode("file.js", "const a = 0;\nconst b = 1;\nconst c = 2;");

    assertThat(sourceFile.getLines(-20, 1).getSourceExcerpt()).isEqualTo("const a = 0;");
    assertThat(sourceFile.getLines(0, 1).getSourceExcerpt()).isEqualTo("const a = 0;");
    assertThat(sourceFile.getLines(4, 1)).isNull();
  }

  @Test
  public void testGetRegion_multilineWithTrailingNewline() {
    SourceFile sourceFile =
        SourceFile.fromCode("file.js", "line1\nline2\nline3\nline4\nline5\nline6\nline7\n");

    Region r1 = sourceFile.getRegion(1);
    assertThat(r1.getBeginningLineNumber()).isEqualTo(1);
    assertThat(r1.getEndingLineNumber()).isEqualTo(6);
    assertThat(r1.getSourceExcerpt()).isEqualTo("line1\nline2\nline3\nline4\nline5\n");

    Region r3 = sourceFile.getRegion(3);
    assertThat(r3.getBeginningLineNumber()).isEqualTo(1);
    assertThat(r3.getEndingLineNumber()).isEqualTo(6);
    assertThat(r3.getSourceExcerpt()).isEqualTo("line1\nline2\nline3\nline4\nline5\n");

    Region r4 = sourceFile.getRegion(4);
    assertThat(r4.getBeginningLineNumber()).isEqualTo(2);
    assertThat(r4.getEndingLineNumber()).isEqualTo(7);
    assertThat(r4.getSourceExcerpt()).isEqualTo("line2\nline3\nline4\nline5\nline6\n");

    Region r5 = sourceFile.getRegion(5);
    assertThat(r5.getBeginningLineNumber()).isEqualTo(3);
    assertThat(r5.getEndingLineNumber()).isEqualTo(8);
    assertThat(r5.getSourceExcerpt()).isEqualTo("line3\nline4\nline5\nline6\nline7\n");

    Region r6 = sourceFile.getRegion(6);
    assertThat(r6.getBeginningLineNumber()).isEqualTo(4);
    assertThat(r6.getEndingLineNumber()).isEqualTo(8);
    assertThat(r6.getSourceExcerpt()).isEqualTo("line4\nline5\nline6\nline7");

    Region r7 = sourceFile.getRegion(7);
    assertThat(r7.getBeginningLineNumber()).isEqualTo(5);
    assertThat(r7.getEndingLineNumber()).isEqualTo(8);
    assertThat(r7.getSourceExcerpt()).isEqualTo("line5\nline6\nline7");

    assertThat(sourceFile.getRegion(8)).isNull();
    assertThat(sourceFile.getRegion(100)).isNull();
  }

  @Test
  public void testGetRegion_multilineWithoutTrailingNewline() {
    SourceFile sourceFile =
        SourceFile.fromCode("file.js", "line1\nline2\nline3\nline4\nline5\nline6");

    Region r1 = sourceFile.getRegion(1);
    assertThat(r1.getBeginningLineNumber()).isEqualTo(1);
    assertThat(r1.getEndingLineNumber()).isEqualTo(6);
    assertThat(r1.getSourceExcerpt()).isEqualTo("line1\nline2\nline3\nline4\nline5\n");

    Region r4 = sourceFile.getRegion(4);
    assertThat(r4.getBeginningLineNumber()).isEqualTo(2);
    assertThat(r4.getEndingLineNumber()).isEqualTo(6);
    assertThat(r4.getSourceExcerpt()).isEqualTo("line2\nline3\nline4\nline5\nline6");

    Region r5 = sourceFile.getRegion(5);
    assertThat(r5.getBeginningLineNumber()).isEqualTo(3);
    assertThat(r5.getEndingLineNumber()).isEqualTo(6);
    assertThat(r5.getSourceExcerpt()).isEqualTo("line3\nline4\nline5\nline6");

    assertThat(sourceFile.getRegion(6)).isNull();

    SourceFile shortFile = SourceFile.fromCode("short.js", "a\nb\nc");
    Region shortR1 = shortFile.getRegion(1);
    assertThat(shortR1.getBeginningLineNumber()).isEqualTo(1);
    assertThat(shortR1.getEndingLineNumber()).isEqualTo(3);
    assertThat(shortR1.getSourceExcerpt()).isEqualTo("a\nb\nc");
    assertThat(shortFile.getRegion(2).getSourceExcerpt()).isEqualTo("a\nb\nc");
    assertThat(shortFile.getRegion(3)).isNull();
  }

  @Test
  public void testGetRegion_singleLineAndEmptyFile() {
    SourceFile singleNoNewline = SourceFile.fromCode("single.js", "only line");
    assertThat(singleNoNewline.getRegion(1)).isNull();
    Region singleZero = singleNoNewline.getRegion(0);
    assertThat(singleZero.getBeginningLineNumber()).isEqualTo(1);
    assertThat(singleZero.getEndingLineNumber()).isEqualTo(1);
    assertThat(singleZero.getSourceExcerpt()).isEqualTo("only line");

    SourceFile singleWithNewline = SourceFile.fromCode("single_nl.js", "only line\n");
    Region singleNl = singleWithNewline.getRegion(1);
    assertThat(singleNl.getBeginningLineNumber()).isEqualTo(1);
    assertThat(singleNl.getEndingLineNumber()).isEqualTo(2);
    assertThat(singleNl.getSourceExcerpt()).isEqualTo("only line");
    assertThat(singleWithNewline.getRegion(2)).isNull();

    SourceFile empty = SourceFile.fromCode("empty.js", "");
    assertThat(empty.getRegion(1)).isNull();
    assertThat(empty.getRegion(5)).isNull();
  }

  @Test
  public void testGetRegion_handlesAllLineTerminators() {
    SourceFile crlfFile = SourceFile.fromCode("crlf.js", "a\r\nb\r\nc\r\nd\r\ne\r\nf\r\n");
    Region crlfMid = crlfFile.getRegion(4);
    assertThat(crlfMid.getBeginningLineNumber()).isEqualTo(2);
    assertThat(crlfMid.getEndingLineNumber()).isEqualTo(7);
    assertThat(crlfMid.getSourceExcerpt()).isEqualTo("b\r\nc\r\nd\r\ne\r\nf\r\n");

    Region crlfEnd = crlfFile.getRegion(6);
    assertThat(crlfEnd.getBeginningLineNumber()).isEqualTo(4);
    assertThat(crlfEnd.getEndingLineNumber()).isEqualTo(7);
    assertThat(crlfEnd.getSourceExcerpt()).isEqualTo("d\r\ne\r\nf");

    // Lone CR, U+2028, and U+2029 are treated as line terminators, matching getLineOffset().
    SourceFile mixedFile = SourceFile.fromCode("mixed.js", "a\rb\nc\u2028d\u2029e\nf\n");
    Region mixedR1 = mixedFile.getRegion(1);
    assertThat(mixedR1.getBeginningLineNumber()).isEqualTo(1);
    assertThat(mixedR1.getEndingLineNumber()).isEqualTo(6);
    assertThat(mixedR1.getSourceExcerpt()).isEqualTo("a\rb\nc\u2028d\u2029e\n");

    Region mixedR4 = mixedFile.getRegion(4);
    assertThat(mixedR4.getBeginningLineNumber()).isEqualTo(2);
    assertThat(mixedR4.getEndingLineNumber()).isEqualTo(7);
    assertThat(mixedR4.getSourceExcerpt()).isEqualTo("b\nc\u2028d\u2029e\nf\n");

    Region mixedR6 = mixedFile.getRegion(6);
    assertThat(mixedR6.getBeginningLineNumber()).isEqualTo(4);
    assertThat(mixedR6.getEndingLineNumber()).isEqualTo(7);
    assertThat(mixedR6.getSourceExcerpt()).isEqualTo("d\u2029e\nf");
    assertThat(mixedFile.getRegion(7)).isNull();

    // Trailing non-LF line terminators at EOF are stripped.
    SourceFile crOnly = SourceFile.fromCode("cr.js", "a\rb\rc\r");
    Region crRegion = crOnly.getRegion(2);
    assertThat(crRegion.getBeginningLineNumber()).isEqualTo(1);
    assertThat(crRegion.getEndingLineNumber()).isEqualTo(4);
    assertThat(crRegion.getSourceExcerpt()).isEqualTo("a\rb\rc");

    SourceFile lsOnly = SourceFile.fromCode("ls.js", "a\u2028b\u2028");
    Region lsRegion = lsOnly.getRegion(1);
    assertThat(lsRegion.getBeginningLineNumber()).isEqualTo(1);
    assertThat(lsRegion.getEndingLineNumber()).isEqualTo(3);
    assertThat(lsRegion.getSourceExcerpt()).isEqualTo("a\u2028b");

    SourceFile psOnly = SourceFile.fromCode("ps.js", "a\u2029b\u2029");
    Region psRegion = psOnly.getRegion(1);
    assertThat(psRegion.getBeginningLineNumber()).isEqualTo(1);
    assertThat(psRegion.getEndingLineNumber()).isEqualTo(3);
    assertThat(psRegion.getSourceExcerpt()).isEqualTo("a\u2029b");
  }

  @Test
  public void testGetRegion_nonAsciiAndSurrogatePairs() {
    SourceFile sourceFile =
        SourceFile.fromCode("unicode.js", "\u00e9\n\uD83D\uDE00x\n\u3042\nline4\nline5\nline6\n");

    Region region = sourceFile.getRegion(4);
    assertThat(region.getBeginningLineNumber()).isEqualTo(2);
    assertThat(region.getEndingLineNumber()).isEqualTo(7);
    assertThat(region.getSourceExcerpt()).isEqualTo("\uD83D\uDE00x\n\u3042\nline4\nline5\nline6\n");
  }

  @Test
  public void testGetRegion_rebuildsAfterCodeReset() throws IOException {
    SourceFile preloaded = SourceFile.fromCode("reset.js", "a\nb\nc\nd\ne\nf\ng\n");
    assertThat(preloaded.getRegion(2).getSourceExcerpt()).isEqualTo("a\nb\nc\nd\ne\n");
    preloaded.setCodeDeprecated("x\ny\nz\n");
    Region updatedPreloaded = preloaded.getRegion(2);
    assertThat(updatedPreloaded.getBeginningLineNumber()).isEqualTo(1);
    assertThat(updatedPreloaded.getEndingLineNumber()).isEqualTo(4);
    assertThat(updatedPreloaded.getSourceExcerpt()).isEqualTo("x\ny\nz");

    Path diskPath = folder.newFile("region_disk.js").toPath();
    MoreFiles.asCharSink(diskPath, UTF_8).write("1\n2\n3\n4\n5\n6\n");
    SourceFile diskFile = SourceFile.fromPath(diskPath, UTF_8);
    assertThat(diskFile.getRegion(4).getSourceExcerpt()).isEqualTo("2\n3\n4\n5\n6\n");

    MoreFiles.asCharSink(diskPath, UTF_8).write("p\nq\n");
    diskFile.clearCachedSource();
    Region updatedDisk = diskFile.getRegion(1);
    assertThat(updatedDisk.getBeginningLineNumber()).isEqualTo(1);
    assertThat(updatedDisk.getEndingLineNumber()).isEqualTo(3);
    assertThat(updatedDisk.getSourceExcerpt()).isEqualTo("p\nq");
    assertThat(diskFile.getRegion(4)).isNull();
  }

  @Test
  public void testGetRegion_missingFileReturnsNull() {
    SourceFile missing = SourceFile.fromFile("/nonexistent/missing_region_test.js");
    assertThat(missing.getRegion(1)).isNull();
  }

  @Test
  public void testGetRegion_succeedsAfterRestoreCachedStateChangesNumLines() throws IOException {
    SourceFile larger = SourceFile.fromCode("larger.js", "a\nb\nc\n");
    var unused1 = larger.getCode();
    larger.restoreCachedStateFrom(
        SourceFileProto.newBuilder().setFilename("larger.js").setNumLinesPlusOne(1000).build());
    assertThat(larger.getRegion(2).getSourceExcerpt()).isEqualTo("a\nb\nc");

    SourceFile smaller = SourceFile.fromCode("smaller.js", "a\nb\nc\nd\ne\nf\n");
    var unused2 = smaller.getCode();
    smaller.restoreCachedStateFrom(
        SourceFileProto.newBuilder().setFilename("smaller.js").setNumLinesPlusOne(2).build());
    assertThat(smaller.getRegion(4).getSourceExcerpt()).isEqualTo("b\nc\nd\ne\nf\n");
  }

  @Test
  public void testFromProtoPreloadedContents() throws IOException {
    SourceFile sourceFile =
        SourceFile.fromProto(
            SourceFileProto.newBuilder()
                .setFilename("file.js")
                .setSourceKind(SourceFileProto.SourceKind.CODE)
                .setPreloadedContents("42")
                .build());

    assertThat(sourceFile.getName()).isEqualTo("file.js");
    assertThat(sourceFile.getCode()).isEqualTo("42");
    assertThat(sourceFile.getNumLines()).isEqualTo(1);
    assertThat(sourceFile.getNumBytes()).isEqualTo(2);
  }

  @Test
  public void testFromProto_getNumLinesAvoidsFileRead() throws IOException {
    // Create a SourceFile pointing to a path that doesn't actually exist.
    SourceFile sourceFile =
        SourceFile.fromProto(
            SourceFileProto.newBuilder()
                .setFilename("file.js")
                .setSourceKind(SourceFileProto.SourceKind.CODE)
                .setFileOnDisk(SourceFileProto.FileOnDisk.getDefaultInstance())
                .setNumLinesPlusOne(2)
                .setNumBytesPlusOne(3)
                .build());

    // Reading the number of lines and bytes should succeed, since that information was
    // included in the proto and shouldn't need to be calculated by reading the file from disk.
    assertThat(sourceFile.getNumLines()).isEqualTo(1);
    assertThat(sourceFile.getNumBytes()).isEqualTo(2);

    // Verify reading the file from disk does fail.
    assertThrows(IOException.class, sourceFile::getCode);
  }

  @Test
  public void testFromProtoPreloadedContents_withNumLinesAndBytes() {
    SourceFile sourceFile =
        SourceFile.fromProto(
            SourceFileProto.newBuilder()
                .setFilename("file.js")
                .setSourceKind(SourceFileProto.SourceKind.CODE)
                .setPreloadedContents("42")
                .setNumLinesPlusOne(2)
                .setNumBytesPlusOne(3)
                .build());

    assertThat(sourceFile.getNumLines()).isEqualTo(1);
    assertThat(sourceFile.getNumBytes()).isEqualTo(2);
  }

  @Test
  public void testGetProto_withoutGetCodeCalls() throws IOException {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");

    SourceFileProto sourceFileProto = sourceFile.getProto();

    assertThat(sourceFileProto)
        .isEqualTo(
            SourceFileProto.newBuilder()
                .setFilename("file.js")
                .setPreloadedContents("42")
                .setSourceKind(SourceFileProto.SourceKind.CODE)
                .build());
  }

  @Test
  public void testGetProto_withGetCodeCalls() throws IOException {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");
    var unused = sourceFile.getCode();

    SourceFileProto sourceFileProto = sourceFile.getProto();

    assertThat(sourceFileProto)
        .isEqualTo(
            SourceFileProto.newBuilder()
                .setFilename("file.js")
                .setPreloadedContents("42")
                // note that numLines and numBytes are only present after a 'getCode' call.
                .setNumLinesPlusOne(2)
                .setNumBytesPlusOne(3)
                .setSourceKind(SourceFileProto.SourceKind.CODE)
                .build());
  }

  @Test
  public void testGetProto_recordsClosureUnawareCodeMark() throws IOException {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");
    sourceFile.markAsClosureUnawareCode();

    SourceFileProto sourceFileProto = sourceFile.getProto();

    assertThat(sourceFileProto)
        .isEqualTo(
            SourceFileProto.newBuilder()
                .setFilename("file.js")
                .setPreloadedContents("42")
                .setIsClosureUnawareCode(true)
                .setSourceKind(SourceFileProto.SourceKind.CODE)
                .build());
  }

  @Test
  public void testGetProto_withGetCodeCalls_andClearCachedSource() throws IOException {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");
    var unused = sourceFile.getCode();
    sourceFile.clearCachedSource();

    SourceFileProto sourceFileProto = sourceFile.getProto();

    assertThat(sourceFileProto)
        .isEqualTo(
            SourceFileProto.newBuilder()
                .setFilename("file.js")
                .setPreloadedContents("42")
                // note that numLines and numBytes are still present, i.e. were not cleared by
                // .clearCachedSource()
                .setNumLinesPlusOne(2)
                .setNumBytesPlusOne(3)
                .setSourceKind(SourceFileProto.SourceKind.CODE)
                .build());
  }

  @Test
  public void testRestoreCachedState_correctNumLines() {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");

    // In the proto, numLines and numBytes are increased by 1 from the actual value.
    sourceFile.restoreCachedStateFrom(
        SourceFileProto.newBuilder()
            .setFilename("file.js")
            .setNumLinesPlusOne(2)
            .setNumBytesPlusOne(3)
            .build());

    assertThat(sourceFile.getNumLines()).isEqualTo(1);
    assertThat(sourceFile.getNumBytes()).isEqualTo(2);
  }

  @Test
  public void testRestoreCachedState_setsClosureUnawareCodeTrue() {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");
    assertThat(sourceFile.isClosureUnawareCode()).isFalse();

    sourceFile.restoreCachedStateFrom(
        SourceFileProto.newBuilder().setFilename("file.js").setIsClosureUnawareCode(true).build());

    assertThat(sourceFile.isClosureUnawareCode()).isTrue();
  }

  @Test
  public void testRestoreCachedState_setsClosureUnawareCodeFalse_protoIsSourceOfTruth() {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");
    sourceFile.markAsClosureUnawareCode();
    assertThat(sourceFile.isClosureUnawareCode()).isTrue();

    sourceFile.restoreCachedStateFrom(
        SourceFileProto.newBuilder().setFilename("file.js").setIsClosureUnawareCode(false).build());

    assertThat(sourceFile.isClosureUnawareCode()).isFalse();
  }

  @Test
  public void testRestoreCachedState_forcesRecalculationIfValuesUnsetInProto() {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");

    sourceFile.restoreCachedStateFrom(
        SourceFileProto.newBuilder()
            .setFilename("file.js")
            // avoid setting numLines and numBytes, so that they default to '0'
            .build());

    assertThat(sourceFile.getNumLines()).isEqualTo(1);
    assertThat(sourceFile.getNumBytes()).isEqualTo(2);
  }

  @Test
  public void testRestoreCachedState_treatsProtoNumLinesAsCanonical() {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");

    assertThat(sourceFile.getNumLines()).isEqualTo(1);

    sourceFile.restoreCachedStateFrom(
        SourceFileProto.newBuilder()
            .setFilename("file.js")
            .setNumLinesPlusOne(1000)
            .build());

    assertThat(sourceFile.getNumLines()).isEqualTo(999);
    assertThat(sourceFile.getNumBytes()).isEqualTo(2);
  }

  @Test
  public void testRestoreCachedState_throwsOnNegativeCounts() {
    SourceFile sourceFile = SourceFile.fromCode("file.js", "42");
    SourceFileProto linesProto =
        SourceFileProto.newBuilder()
            .setFilename("file.js")
            .setNumLinesPlusOne(-1)
            .build();
    assertThrows(
        IllegalStateException.class,
        () -> sourceFile.restoreCachedStateFrom(linesProto));

    SourceFileProto bytesProto =
        SourceFileProto.newBuilder()
            .setFilename("file.js")
            .setNumBytesPlusOne(-1)
            .build();
    assertThrows(
        IllegalStateException.class,
        () -> sourceFile.restoreCachedStateFrom(bytesProto));
  }

  @Test
  public void testFromProto_throwsOnNegativeCounts() {
    SourceFileProto linesProto =
        SourceFileProto.newBuilder()
            .setFilename("file.js")
            .setSourceKind(SourceFileProto.SourceKind.CODE)
            .setPreloadedContents("42")
            .setNumLinesPlusOne(-1)
            .build();
    assertThrows(
        IllegalStateException.class,
        () -> SourceFile.fromProto(linesProto));

    SourceFileProto bytesProto =
        SourceFileProto.newBuilder()
            .setFilename("file.js")
            .setSourceKind(SourceFileProto.SourceKind.CODE)
            .setPreloadedContents("42")
            .setNumBytesPlusOne(-1)
            .build();
    assertThrows(
        IllegalStateException.class,
        () -> SourceFile.fromProto(bytesProto));
  }

  @Test
  public void testStripConfigSegment_barePrefixes() {
    assertThat(SourceFile.stripConfigSegment("bin/foo/bar.js")).isEqualTo("foo/bar.js");
    assertThat(SourceFile.stripConfigSegment("genfiles/foo/bar.js")).isEqualTo("foo/bar.js");
    assertThat(SourceFile.stripConfigSegment("testlogs/foo/bar.js")).isEqualTo("foo/bar.js");
  }

  @Test
  public void testStripConfigSegment_blazeOutPrefixes() {
    assertThat(SourceFile.stripConfigSegment("blaze-out/k8-opt/bin/foo/bar.js"))
        .isEqualTo("foo/bar.js");
    assertThat(SourceFile.stripConfigSegment("blaze-out/k8-fastbuild/genfiles/foo/bar.js"))
        .isEqualTo("foo/bar.js");
    assertThat(SourceFile.stripConfigSegment("blaze-out/k8-dbg/testlogs/foo/bar.js"))
        .isEqualTo("foo/bar.js");
    assertThat(SourceFile.stripConfigSegment("/execroot/workspace/blaze-out/k8-opt/bin/foo/bar.js"))
        .isEqualTo("foo/bar.js");
  }

  @Test
  public void testStripConfigSegment_bazelOutPrefixes() {
    assertThat(SourceFile.stripConfigSegment("bazel-out/k8-opt/bin/foo/bar.js"))
        .isEqualTo("foo/bar.js");
    assertThat(
            SourceFile.stripConfigSegment("bazel-out/darwin_arm64-fastbuild/genfiles/foo/bar.js"))
        .isEqualTo("foo/bar.js");
    assertThat(SourceFile.stripConfigSegment("bazel-out/host/testlogs/foo/bar.js"))
        .isEqualTo("foo/bar.js");
    assertThat(SourceFile.stripConfigSegment("workspace/bazel-out/k8-opt/bin/foo/bar.js"))
        .isEqualTo("foo/bar.js");
  }

  @Test
  public void testStripConfigSegment_unalteredPaths() {
    assertThat(SourceFile.stripConfigSegment("foo/bar.js")).isEqualTo("foo/bar.js");
    assertThat(SourceFile.stripConfigSegment("my_bin/foo.js")).isEqualTo("my_bin/foo.js");
    assertThat(SourceFile.stripConfigSegment("foo/bin/bar.js")).isEqualTo("foo/bin/bar.js");
    assertThat(SourceFile.stripConfigSegment("blaze-out/k8-opt")).isEqualTo("blaze-out/k8-opt");
    assertThat(SourceFile.stripConfigSegment("blaze-out/")).isEqualTo("blaze-out/");
    assertThat(SourceFile.stripConfigSegment("blaze-out/k8-opt/other/foo.js"))
        .isEqualTo("blaze-out/k8-opt/other/foo.js");
    assertThat(SourceFile.stripConfigSegment("bazel-out/")).isEqualTo("bazel-out/");
    assertThat(SourceFile.stripConfigSegment("bazel-out/k8-opt/other/foo.js"))
        .isEqualTo("bazel-out/k8-opt/other/foo.js");
    assertThat(SourceFile.stripConfigSegment("")).isEmpty();
  }

  @Test
  public void testCanonicalizePathForMatching() {
    assertThat(SourceFile.canonicalizePathForMatching("blaze-out/k8-opt/bin/foo/bar.js"))
        .isEqualTo("foo/bar.js");
    assertThat(SourceFile.canonicalizePathForMatching("bazel-out/k8-opt/bin/foo/bar.js"))
        .isEqualTo("foo/bar.js");
    assertThat(SourceFile.canonicalizePathForMatching("bin/foo/bar.js")).isEqualTo("foo/bar.js");
    assertThat(SourceFile.canonicalizePathForMatching("foo/bar.js")).isEqualTo("foo/bar.js");
  }

  @Test
  public void testRestoreCachedState_canonicalizedPathMatching() {
    SourceFile sourceFile = SourceFile.fromCode("blaze-out/k8-opt/bin/foo/bar.js", "42");

    // Restoring state succeeds when paths match after canonicalization.
    sourceFile.restoreCachedStateFrom(
        SourceFileProto.newBuilder()
            .setFilename("foo/bar.js")
            .setNumLinesPlusOne(10)
            .setNumBytesPlusOne(20)
            .build());

    assertThat(sourceFile.getNumLines()).isEqualTo(9);
    assertThat(sourceFile.getNumBytes()).isEqualTo(19);

    // Also verify restoring with bare bin/ prefix in proto vs blaze-out in SourceFile.
    sourceFile.restoreCachedStateFrom(
        SourceFileProto.newBuilder()
            .setFilename("bin/foo/bar.js")
            .setNumLinesPlusOne(15)
            .setNumBytesPlusOne(25)
            .build());

    assertThat(sourceFile.getNumLines()).isEqualTo(14);
    assertThat(sourceFile.getNumBytes()).isEqualTo(24);

    // Mismatched path should throw IllegalStateException.
    SourceFileProto protoSourceFile =
        SourceFileProto.newBuilder().setFilename("bazel-out/k8-opt/bin/other/bar.js").build();
    assertThrows(
        IllegalStateException.class, () -> sourceFile.restoreCachedStateFrom(protoSourceFile));
  }

  @Test
  public void testMakeWithNodeOnMissingOnDiskSourceFileDoesNotPanic() {
    SourceFile missingSf =
        SourceFile.builder()
            .withOriginalPath(
                "third_party/java_src/jscomp/java/com/google/javascript/jscomp/js/es6/util/construct.js")
            .withPath("/nonexistent/stage2/sandbox/es6/util/construct.js")
            .withKind(SourceKind.STRONG)
            .build();

    Node node = IR.string("Reflect");
    node.setLinenoCharno(57, 25);
    node.setLength(7);
    node.setStaticSourceFile(missingSf);

    DiagnosticType diag =
        DiagnosticType.warning(
            "JSC_INSUFFICIENT_OUTPUT_VERSION", "feature {0} requires newer language_out");
    JSError err = JSError.make(node, diag, "Reflect.setPrototypeOf");
    assertThat(err.sourceName())
        .isEqualTo(
            "third_party/java_src/jscomp/java/com/google/javascript/jscomp/js/es6/util/construct.js");
    assertThat(err.getLineNumber()).isEqualTo(57);
    assertThat(err.charno()).isEqualTo(25);
    assertThat(err.length()).isEqualTo(7);
    assertThrows(IllegalArgumentException.class, err::getNodeSourceOffset);
  }

  @Test
  public void testMissingOnDiskSourceFileGetLineOffsetPanicsFailFast() {
    SourceFile missingSf =
        SourceFile.builder()
            .withOriginalPath(
                "third_party/java_src/jscomp/java/com/google/javascript/jscomp/js/es6/util/construct.js")
            .withPath("/nonexistent/stage2/sandbox/es6/util/construct.js")
            .withKind(SourceKind.STRONG)
            .build();

    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> missingSf.getLineOffset(57));
    assertThat(ex).hasMessageThat().contains("Expected line number between 1 and 1");
  }

  @Test
  public void testSupportedAndUnsupportedCharsets() throws IOException {
    Path file = folder.newFile("charset_test.js").toPath();
    Files.writeString(file, "var x = 1;", US_ASCII);
    assertThat(SourceFile.fromPath(file, US_ASCII).getCode()).isEqualTo("var x = 1;");
    assertThat(SourceFile.fromPath(file, UTF_8).getCode()).isEqualTo("var x = 1;");

    SourceFile.Builder builder = SourceFile.builder();
    assertThrows(NullPointerException.class, () -> builder.withCharset(null));

    IllegalArgumentException builderEx =
        assertThrows(IllegalArgumentException.class, () -> builder.withCharset(ISO_8859_1));
    assertThat(builderEx).hasMessageThat().contains("Only US-ASCII and UTF-8 are supported.");

    IllegalArgumentException fromFileEx =
        assertThrows(
            IllegalArgumentException.class, () -> SourceFile.fromFile(file.toString(), UTF_16));
    assertThat(fromFileEx).hasMessageThat().contains("Only US-ASCII and UTF-8 are supported.");

    IllegalArgumentException fromNonexistentZipEx =
        assertThrows(
            IllegalArgumentException.class,
            () -> SourceFile.fromZipFile("/nonexistent/charset_test.js.zip", ISO_8859_1));
    assertThat(fromNonexistentZipEx)
        .hasMessageThat()
        .contains("Only US-ASCII and UTF-8 are supported.");

    Path emptyZipPath = folder.newFile("empty_charset_test.js.zip").toPath();
    try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(emptyZipPath.toFile()))) {
      zos.putNextEntry(new ZipEntry("README.txt"));
      zos.write("not js".getBytes(UTF_8));
      zos.closeEntry();
    }
    try (InputStream zipInput = Files.newInputStream(emptyZipPath)) {
      IllegalArgumentException fromEmptyZipInputEx =
          assertThrows(
              IllegalArgumentException.class,
              () -> SourceFile.fromZipInput(emptyZipPath.toString(), zipInput, ISO_8859_1));
      assertThat(fromEmptyZipInputEx)
          .hasMessageThat()
          .contains("Only US-ASCII and UTF-8 are supported.");
    }

    SourceFileProto fileOnDiskProto =
        SourceFileProto.newBuilder()
            .setFilename("a.js")
            .setSourceKind(SourceFileProto.SourceKind.CODE)
            .setFileOnDisk(
                SourceFileProto.FileOnDisk.newBuilder()
                    .setActualPath(file.toString())
                    .setCharset("ISO-8859-1"))
            .build();
    IllegalArgumentException fromFileProtoEx =
        assertThrows(IllegalArgumentException.class, () -> SourceFile.fromProto(fileOnDiskProto));
    assertThat(fromFileProtoEx).hasMessageThat().contains("Only US-ASCII and UTF-8 are supported.");

    SourceFileProto zipEntryProto =
        SourceFileProto.newBuilder()
            .setFilename("a.js")
            .setSourceKind(SourceFileProto.SourceKind.CODE)
            .setZipEntry(
                SourceFileProto.ZipEntryOnDisk.newBuilder()
                    .setZipPath(emptyZipPath.toString())
                    .setEntryName("a.js")
                    .setCharset("UTF-16"))
            .build();
    IllegalArgumentException fromZipProtoEx =
        assertThrows(IllegalArgumentException.class, () -> SourceFile.fromProto(zipEntryProto));
    assertThat(fromZipProtoEx).hasMessageThat().contains("Only US-ASCII and UTF-8 are supported.");
  }

  private static String stringOfLength(int length) {
    StringBuilder builder = new StringBuilder();
    for (int i = 0; i < length; i++) {
      builder.append('a');
    }
    return builder.toString();
  }
}
