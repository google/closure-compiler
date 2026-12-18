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

package com.google.javascript.jscomp;

import java.util.regex.Pattern;

/** Well-known JSCompiler conformance constants shared with conformance tooling. */
public final class ConformanceConstants {

  /**
   * Default regex removed from the start of paths when checking conformance allowlists, {@code
   * only_apply_to}, and {@code only_apply_to_regexp}.
   */
  public static final Pattern DEFAULT_REMOVE_REGEX_FROM_PATH =
      Pattern.compile("^((.*/)?google3/)?(/?(blaze|bazel)-out/[^/]+/(bin|genfiles)/)?");

  private ConformanceConstants() {}
}
