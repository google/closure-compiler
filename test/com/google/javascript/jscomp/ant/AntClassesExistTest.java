/*
 * Copyright 2020 The Closure Compiler Authors.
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

package com.google.javascript.jscomp.ant;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class AntClassesExistTest {

  @Test
  public void antClassesExist() {
    assertThat(new AntErrorManager(null, null)).isNotNull();
    assertThat(new CompileTask()).isNotNull();
    assertThat(new Warning()).isNotNull();
  }

  @Test
  public void compileTaskCharsetValidation() {
    CompileTask task = new CompileTask();
    task.setEncoding("UTF-8");
    task.setEncoding("US-ASCII");
    task.setEncoding("ascii");
    task.setOutputEncoding("UTF-8");
    task.setOutputEncoding("US-ASCII");
    task.setOutputEncoding("utf8");

    RuntimeException unsupportedEncodingEx =
        assertThrows(RuntimeException.class, () -> task.setEncoding("KOI8-R"));
    assertThat(unsupportedEncodingEx.getClass().getName())
        .isEqualTo("org.apache.tools.ant.BuildException");
    assertThat(unsupportedEncodingEx)
        .hasMessageThat()
        .contains("Only US-ASCII and UTF-8 are supported.");

    RuntimeException unsupportedOutputEncodingEx =
        assertThrows(RuntimeException.class, () -> task.setOutputEncoding("ISO-8859-1"));
    assertThat(unsupportedOutputEncodingEx.getClass().getName())
        .isEqualTo("org.apache.tools.ant.BuildException");
    assertThat(unsupportedOutputEncodingEx)
        .hasMessageThat()
        .contains("Only US-ASCII and UTF-8 are supported.");

    RuntimeException invalidEncodingEx =
        assertThrows(RuntimeException.class, () -> task.setEncoding("Bogus"));
    assertThat(invalidEncodingEx.getClass().getName())
        .isEqualTo("org.apache.tools.ant.BuildException");
    assertThat(invalidEncodingEx)
        .hasMessageThat()
        .contains("Invalid 'encoding' option value (Bogus)");

    RuntimeException invalidOutputEncodingEx =
        assertThrows(RuntimeException.class, () -> task.setOutputEncoding("Bogus"));
    assertThat(invalidOutputEncodingEx.getClass().getName())
        .isEqualTo("org.apache.tools.ant.BuildException");
    assertThat(invalidOutputEncodingEx)
        .hasMessageThat()
        .contains("Invalid 'outputEncoding' option value (Bogus)");
  }
}
