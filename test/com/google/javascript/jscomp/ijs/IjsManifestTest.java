/*
 * Copyright 2026 The Closure Compiler Authors.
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

package com.google.javascript.jscomp.ijs;

import static com.google.common.truth.Truth.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class IjsManifestTest {
  @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

  private static IjsManifest parseManifest(String content) throws Exception {
    try (BufferedReader reader = new BufferedReader(new StringReader(content))) {
      return IjsManifest.parse(reader);
    }
  }

  @Test
  public void testFromFile_parsesManifestAndIgnoresHeadersAndBlankLines() throws Exception {
    Path manifestPath = temporaryFolder.getRoot().toPath().resolve("manifest.pmf");
    Files.writeString(
        manifestPath,
        """
        {externs}
        ext.js

        [weak]
        weak.js

        <main>
        pkg/used.js
        """,
        UTF_8);

    IjsManifest manifest = IjsManifest.fromFile(manifestPath);

    assertThat(manifest.allowsIjsPath("ext.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("weak.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg/used.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg/unused.js.i.js")).isFalse();
    assertThat(manifest.allowsIjsPath("{externs}.i.js")).isFalse();
    assertThat(manifest.allowsIjsPath("[weak].i.js")).isFalse();
    assertThat(manifest.allowsIjsPath("<main>.i.js")).isFalse();
  }

  @Test
  public void testAllowsIjsPath_preservesNonIjsFilenamesForDownstreamValidation() throws Exception {
    IjsManifest manifest = parseManifest("<main>\npkg/used.js\n");

    assertThat(manifest.allowsIjsPath("pkg/not_ijs.js")).isTrue();
    assertThat(manifest.allowsIjsPath("unlisted_no_extension")).isTrue();
  }

  @Test
  public void testAllowsIjsPath_normalizesIjsOutDirectory() throws Exception {
    IjsManifest manifest =
        parseManifest(
            """
            <main>
            dir/root_tree.js
            pkg_a/dir/tree.js
            pkg_a/outer_ijs_out/inner/file.js
            """);

    assertThat(manifest.allowsIjsPath("dir_ijs_out/root_tree.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/dir_ijs_out/tree.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/outer_ijs_out/inner_ijs_out/file.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/dir_ijs_out/unlisted.js.i.js")).isFalse();
  }

  @Test
  public void testAllowsIjsPath_matchesConcatenatedDirectories() throws Exception {
    IjsManifest manifest =
        parseManifest(
            """
            <main>
            root_gen/file.js
            pkg_a/concat_dir/nested/generated.js
            """);

    assertThat(manifest.allowsIjsPath("root_gen.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/concat_dir.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/concat_dir/nested.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/other_dir.i.js")).isFalse();
  }

  @Test
  public void testAllowsIjsPath_matchesCrossPackageSubpathsWithoutCollidingOnBasenames()
      throws Exception {
    IjsManifest manifest =
        parseManifest(
            """
            <main>
            top_level.js
            pkg_b/cross.js
            pkg_c/sub/gen_dir/nested.js
            """);

    assertThat(manifest.allowsIjsPath("pkg_a/pkg_b/cross.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("outer/pkg_a/pkg_b/cross.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/pkg_c/sub/gen_dir.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/pkg_c/sub_ijs_out/gen_dir/nested.js.i.js")).isTrue();
    // Single-segment stripping should not match bare root-level filenames.
    assertThat(manifest.allowsIjsPath("pkg_a/top_level.js.i.js")).isFalse();
    assertThat(manifest.allowsIjsPath("pkg_a/pkg_b/other.js.i.js")).isFalse();
  }

  @Test
  public void testAllowsIjsPath_preservesTruncatedFilenamesAndDirectories() throws Exception {
    IjsManifest manifest = parseManifest("<main>\npkg_a/used.js\n");

    assertThat(manifest.allowsIjsPath("transpiled_filename_too_long_1234.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/transpiled_filename_too_long_1234.js.i.js")).isTrue();
    assertThat(
            manifest.allowsIjsPath(
                "pkg_a/transpiled_filename_too_long_5678_ijs_out/nested.js.i.js"))
        .isTrue();
    assertThat(manifest.allowsIjsPath("pkg_a/not_transpiled_filename_too_long_1234.js.i.js"))
        .isFalse();
  }

  @Test
  public void testParse_emptyAndHeaderOnlyManifestsRejectAllIjsInputs() throws Exception {
    IjsManifest emptyManifest = parseManifest("");

    assertThat(emptyManifest.allowsIjsPath("ext.js.i.js")).isFalse();
    assertThat(emptyManifest.allowsIjsPath("pkg/used.js.i.js")).isFalse();

    IjsManifest headerOnlyManifest =
        parseManifest(
            """
            {externs}

            [weak]
            <main>
            """);

    assertThat(headerOnlyManifest.allowsIjsPath("ext.js.i.js")).isFalse();
    assertThat(headerOnlyManifest.allowsIjsPath("pkg/used.js.i.js")).isFalse();
    assertThat(headerOnlyManifest.allowsIjsPath("{externs}.i.js")).isFalse();
    assertThat(headerOnlyManifest.allowsIjsPath("[weak].i.js")).isFalse();
    assertThat(headerOnlyManifest.allowsIjsPath("<main>.i.js")).isFalse();
  }

  @Test
  public void testAllowsIjsPath_isolatesSameBasenameAcrossMultiSegmentPackages() throws Exception {
    IjsManifest manifest = parseManifest("<main>\npkg_a/foo.js\n");

    assertThat(manifest.allowsIjsPath("pkg_a/foo.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_x/pkg_a/foo.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("pkg_b/foo.js.i.js")).isFalse();
    assertThat(manifest.allowsIjsPath("pkg_a/sub/foo.js.i.js")).isFalse();
  }

  @Test
  public void testAllowsIjsPath_collectsSharedMultiLevelAncestorDirectories() throws Exception {
    IjsManifest manifest =
        parseManifest(
            """
            <main>
            a/b/c/one.js
            a/b/c/two.js
            """);

    assertThat(manifest.allowsIjsPath("a.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("a/b.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("a/b/c.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("a/b/c/one.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("a/b/c/two.js.i.js")).isTrue();
    assertThat(manifest.allowsIjsPath("a/other.i.js")).isFalse();
    assertThat(manifest.allowsIjsPath("a/b/other.i.js")).isFalse();
    assertThat(manifest.allowsIjsPath("a/b/c/other.js.i.js")).isFalse();
  }

  @Test
  public void testAllowsIjsPath_rejectsDegeneratePathBoundaries() throws Exception {
    IjsManifest manifest = parseManifest("<main>\npkg/foo/nested.js\n");

    assertThat(manifest.allowsIjsPath(".i.js")).isFalse();
    assertThat(manifest.allowsIjsPath("pkg/.i.js")).isFalse();
    assertThat(manifest.allowsIjsPath("pkg/foo_ijs_out.i.js")).isFalse();
  }
}
