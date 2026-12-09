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

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.common.collect.ImmutableSet;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Manifest of allowed root-relative source paths produced by JsTrimmer, used to filter {@code
 * --ijs} inputs before closure-compiler parses them.
 */
public final class IjsManifest {
  private static final String IJS_SUFFIX = ".i.js";
  private static final String IJS_OUT_SUFFIX = "_ijs_out/";
  private static final String TRUNCATED_FILENAME_PREFIX = "transpiled_filename_too_long_";

  private final ImmutableSet<String> allowedFiles;
  private final ImmutableSet<String> allowedDirs;

  private IjsManifest(ImmutableSet<String> allowedFiles, ImmutableSet<String> allowedDirs) {
    this.allowedFiles = allowedFiles;
    this.allowedDirs = allowedDirs;
  }

  /** Reads and parses a JsTrimmer manifest file from {@code manifestPath}. */
  public static IjsManifest fromFile(Path manifestPath) throws IOException {
    try (BufferedReader reader = Files.newBufferedReader(manifestPath, UTF_8)) {
      return parse(reader);
    }
  }

  /** Parses manifest lines from {@code reader}, ignoring empty lines and section headers. */
  public static IjsManifest parse(BufferedReader reader) throws IOException {
    ImmutableSet.Builder<String> allowedFilesBuilder = ImmutableSet.builder();
    String line;
    while ((line = reader.readLine()) != null) {
      if (isIgnoredManifestLine(line)) {
        continue;
      }
      allowedFilesBuilder.add(line);
    }
    ImmutableSet<String> allowedFiles = allowedFilesBuilder.build();
    return new IjsManifest(allowedFiles, collectAllowedDirectories(allowedFiles));
  }

  /**
   * Returns whether a module-root-relative {@code --ijs} input path should be kept.
   *
   * <p>Paths not ending in {@code .i.js} return {@code true} so downstream validation can report
   * {@link IjsErrors#BAD_IJS_FILE_NAME}.
   */
  public boolean allowsIjsPath(String relativeIjsPath) {
    if (!relativeIjsPath.endsWith(IJS_SUFFIX)) {
      return true;
    }
    String relativeNonIjsName =
        relativeIjsPath.substring(0, relativeIjsPath.length() - IJS_SUFFIX.length());
    String normalized = normalizeIjsTreeArtifactPath(relativeNonIjsName);
    return isAllowedNormalizedPath(normalized);
  }

  private static boolean isIgnoredManifestLine(String line) {
    if (line.isEmpty()) {
      return true;
    }
    char first = line.charAt(0);
    return first == '{' || first == '<' || first == '[';
  }

  private static String normalizeIjsTreeArtifactPath(String path) {
    int idx = path.lastIndexOf(IJS_OUT_SUFFIX);
    if (idx < 0) {
      return path;
    }
    return path.substring(0, idx) + path.substring(idx + IJS_OUT_SUFFIX.length() - 1);
  }

  private static ImmutableSet<String> collectAllowedDirectories(ImmutableSet<String> allowedFiles) {
    Set<String> allowedDirs = new LinkedHashSet<>();
    for (String allowed : allowedFiles) {
      int slash = allowed.lastIndexOf('/');
      while (slash > 0) {
        if (!allowedDirs.add(allowed.substring(0, slash))) {
          break;
        }
        slash = allowed.lastIndexOf('/', slash - 1);
      }
    }
    return ImmutableSet.copyOf(allowedDirs);
  }

  private boolean isAllowedNormalizedPath(String normalizedPath) {
    if (isDirectlyAllowed(normalizedPath)) {
      return true;
    }
    // Cross-package srcs in js_library emit .i.js files under the consuming package directory
    // (e.g. pkg_a/pkg_b/file.js.i.js for //pkg_b:file.js), while summaries record the original
    // root-relative path (pkg_b/file.js). Similarly, tree-artifact directory srcs without per-file
    // .i.js outputs emit a concatenated <dir>.i.js while summaries record <dir>/<file>.js inside
    // it.
    int lastSlash = normalizedPath.lastIndexOf('/');
    int slash = normalizedPath.indexOf('/');
    while (slash >= 0 && slash < lastSlash) {
      if (isDirectlyAllowed(normalizedPath.substring(slash + 1))) {
        return true;
      }
      slash = normalizedPath.indexOf('/', slash + 1);
    }
    // Preserve truncated filenames and files inside truncated tree-artifact directories.
    return normalizedPath.startsWith(TRUNCATED_FILENAME_PREFIX)
        || normalizedPath.contains("/" + TRUNCATED_FILENAME_PREFIX);
  }

  private boolean isDirectlyAllowed(String path) {
    return allowedFiles.contains(path) || allowedDirs.contains(path);
  }
}
