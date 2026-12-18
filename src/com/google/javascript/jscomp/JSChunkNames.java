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

/** Well-known synthetic JSCompiler chunk names shared with build and manifest tooling. */
public final class JSChunkNames {

  /**
   * The name of the artificial chunk containing all weak sources. Regardless of the chunk spec,
   * weak sources are moved into this chunk, which is made to depend on every other chunk. This is
   * necessary so that removing weak sources (as an optimization) does not accidentally remove
   * namespace declarations whose existence strong sources rely upon.
   */
  public static final String WEAK_CHUNK_NAME = "$weak$";

  private JSChunkNames() {}
}
