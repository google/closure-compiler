/*
 * Copyright 2014 The Closure Compiler Authors.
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

import com.google.common.base.Optional;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.javascript.jscomp.CompilerOptions.ConformanceReportingMode;
import com.google.javascript.jscomp.deps.ModuleLoader.ResolutionMode;
import com.google.protobuf.TextFormat;
import com.google.protobuf.TextFormat.ParseException;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Tests for {@link CheckConformance}. */
@RunWith(JUnit4.class)
public final class CheckConformanceTest extends CompilerTestCase {
  private String configuration;

  private String baseConfiguration;
  private String extendingConfiguration;
  private ConformanceReportingMode reportingMode =
      ConformanceReportingMode.IGNORE_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
  private ImmutableMap<String, String> browserResolverPrefixReplacements = ImmutableMap.of();
  private Optional<Pattern> conformanceRemoveRegexFromPath = Optional.absent();

  private static final String EXTERNS =
      DEFAULT_EXTERNS
          + """
          /** @constructor */ function Window() {};
          /** @type {Window} */ var window;
          /** @type {Function} */ Arguments.prototype.callee;
          /** @type {Function} */ Arguments.prototype.caller;
          /** @type {Arguments} */ var arguments;
          /** @constructor
           * @param {*=} opt_message
           * @param {*=} opt_file
           * @param {*=} opt_line
           * @return {!Error}
          */
          function Error(opt_message, opt_file, opt_line) {};
          function alert(y) {};
          /** @constructor */ function ObjectWithNoProps() {};
          function eval() {}
          """;

  private static final String DEFAULT_CONFORMANCE =
      """
      requirement: {
        type: BANNED_NAME
        value: 'eval'
         error_message: 'eval is not allowed'
      }

      requirement: {
        type: BANNED_PROPERTY
        value: 'Arguments.prototype.callee'
        error_message: 'Arguments.prototype.callee is not allowed'
      }
      """;

  public CheckConformanceTest() {
    super(EXTERNS);
  }

  @Override
  @Before
  public void setUp() throws Exception {
    super.setUp();
    enableTypeCheck();
    enableClosurePass();
    enableClosurePassForExpected();
    enableRewriteClosureCode();
    configuration = DEFAULT_CONFORMANCE;
    browserResolverPrefixReplacements = ImmutableMap.of();
    conformanceRemoveRegexFromPath = Optional.absent();
    ignoreWarnings(DiagnosticGroups.MISSING_PROPERTIES);
  }

  @Override
  protected CompilerOptions getOptions() {
    CompilerOptions options = super.getOptions();
    if (!browserResolverPrefixReplacements.isEmpty()) {
      options.setBrowserResolverPrefixReplacements(browserResolverPrefixReplacements);
    }
    if (conformanceRemoveRegexFromPath.isPresent()) {
      options.setConformanceRemoveRegexFromPath(conformanceRemoveRegexFromPath);
    }
    return options;
  }

  @Override
  protected CompilerPass getProcessor(final Compiler compiler) {
    ConformanceConfig.Builder builder = ConformanceConfig.newBuilder();
    ConformanceConfig.Builder baseBuilder = ConformanceConfig.newBuilder();
    ConformanceConfig.Builder extendingBuilder = ConformanceConfig.newBuilder();
    try {
      TextFormat.merge(configuration, builder);
      if (baseConfiguration != null) {
        TextFormat.merge(baseConfiguration, baseBuilder);
      }
      if (extendingConfiguration != null) {
        TextFormat.merge(extendingConfiguration, extendingBuilder);
      }
    } catch (ParseException e) {
      throw new RuntimeException(e);
    }

    return new CheckConformance(
        compiler,
        ImmutableList.of(builder.build(), baseBuilder.build(), extendingBuilder.build()),
        reportingMode);
  }

  @Test
  public void testViolation1() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
        }
        """;

    testWarning("eval()", CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(
        "Function.prototype.name; eval.name.length", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testViolation_templateLiteralInvalidWithEscapeSequence() {
    configuration =
        """
        requirement: {
          type: BANNED_STRING_REGEX
          value: '.*blah.*'
          error_message: 'Example error message'
        }
        """;

    // invalid escape sequence is not allowed for template literals
    testError("`\\000`", RhinoErrorReporter.PARSE_ERROR);
    // invalid escape sequence is allowed for tagged template literals
    testNoWarning("function f(x) {  } f`\\000`;");

    testWarning("`blah`", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning("function f(x) {  } f`\\000blah\\000`;", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testViolation2() {
    testWarning("function f() { arguments.callee }", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testConfigFile() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          config_file: 'foo_conformance_proto.txt'
          error_message: 'eval is not allowed'
        }
        """;

    testWarning("eval()", CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(
        "Function.prototype.name; eval.name.length",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: eval is not allowed\n  defined in foo_conformance_proto.txt");
  }

  @Test
  public void testNotViolation1() {
    testNoWarning(
        """
        /** @constructor */ function Foo() { this.callee = 'string'; }
        /** @constructor */ function Bar() { this.callee = 1; }


        function f() {
          var x;
          switch(random()) {
            case 1:
              x = new Foo();
              break;
            case 2:
              x = new Bar();
              break;
            default:
              return;
          }
          var z = x.callee;
        }
        """);
  }

  @Test
  public void testNotViolation2() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'location'
          error_message: 'location is not allowed'
        }
        """;
    testNoWarning("function f() { var location = null; }");
  }

  @Test
  public void testMaybeViolation1() {
    testWarning("function f() { y.callee }", CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);

    testWarning(
        "function f() { new Foo().callee }", CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);

    testWarning(
        "function f() { new Object().callee }", CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);

    testWarning(
        "function f() { /** @type {*} */ var x; x.callee }",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);

    testNoWarning("function f() {/** @const */ var x = {}; x.callee = 1; x.callee}");
  }

  @Test
  public void testBadWhitelist1() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'placeholder'
          whitelist_regexp: '('
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: invalid regex pattern
        Requirement spec:
        error_message: "placeholder"
        whitelist_regexp: "("
        type: BANNED_NAME
        value: "eval"
        """);
  }

  @Test
  public void testBadAllowlist1() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'placeholder'
          allowlist_regexp: '('
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: invalid regex pattern
        Requirement spec:
        error_message: "placeholder"
        type: BANNED_NAME
        value: "eval"
        allowlist_regexp: "("
        """);
  }

  @Test
  public void testAllowlistRegexpRejectsLookaround() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'placeholder'
          allowlist_regexp: '(?!excluded)testcode'
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: invalid regex pattern
        Requirement spec:
        error_message: "placeholder"
        type: BANNED_NAME
        value: "eval"
        allowlist_regexp: "(?!excluded)testcode"
        """);
  }

  @Test
  public void testAllowlistRegexpRejectsBackreference() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'placeholder'
          allowlist_regexp: '(test)\\\\1'
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: invalid regex pattern
        Requirement spec:
        error_message: "placeholder"
        type: BANNED_NAME
        value: "eval"
        allowlist_regexp: "(test)\\\\1"
        """);
  }

  @Test
  public void testAllowlistRegexpRejectsDuplicateNamedGroupAcrossBranches() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'placeholder'
          allowlist_regexp: '(?P<name>foo)'
          allowlist_regexp: '(?P<name>bar)'
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: invalid regex pattern
        Requirement spec:
        error_message: "placeholder"
        type: BANNED_NAME
        value: "eval"
        allowlist_regexp: "(?P<name>foo)"
        allowlist_regexp: "(?P<name>bar)"
        """);
  }

  @Test
  public void testAllowlistRegexpIsolatesInlineFlagsAcrossBranches() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist_regexp: '(?i)foo\\\\.js'
          allowlist_regexp: 'bar\\\\.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("FOO.js", "eval();")));
    testNoWarning(srcs(SourceFile.fromCode("bar.js", "eval();")));
    testWarning(
        srcs(SourceFile.fromCode("BAR.js", "eval();")),
        warning(CheckConformance.CONFORMANCE_VIOLATION));
  }

  @Test
  public void testBannedStringRegexIsolatesInlineFlagsAcrossBranches() {
    configuration =
        """
        requirement: {
          type: BANNED_STRING_REGEX
          value: '(?s)a.b'
          value: 'c.d'
          error_message: 'banned string'
        }
        """;

    testWarning("const s = 'a\\nb';", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning("const s = 'cxd';", CheckConformance.CONFORMANCE_VIOLATION);
    testNoWarning("const s = 'c\\nd';");
  }

  @Test
  public void testViolationWhitelisted1() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist: 'testcode'
        }
        """;

    testNoWarning("eval()");
  }

  @Test
  public void testViolationAllowlisted1() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist: 'testcode'
        }
        """;

    testNoWarning("eval()");
  }

  @Test
  public void testViolationWhitelistedAndAllowlistedDuplicated1() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist: 'testcode'
          allowlist: 'testcode'
        }
        """;

    testNoWarning("eval()");
  }

  @Test
  public void testViolationWhitelistedByWhitelistEntryPrefix() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist_entry {
            prefix: 'testcode'
          }
        }
        """;

    testNoWarning("eval()");
  }

  @Test
  public void testViolationAllowlistedByAllowlistEntryPrefix() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist_entry {
            prefix: 'testcode'
          }
        }
        """;

    testNoWarning("eval()");
  }

  @Test
  public void testViolationWhitelistedByWhitelistEntryRegexp() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist_entry {
            regexp: 'tes..ode'
          }
        }
        """;

    testNoWarning("eval()");
  }

  @Test
  public void testViolationAllowlistedByAllowlistEntryRegexp() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist_entry {
            regexp: 'tes..ode'
          }
        }
        """;

    testNoWarning("eval()");
  }

  @Test
  public void testViolationWhitelisted2() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist_regexp: 'code$'
        }
        """;

    testNoWarning("eval()");
  }

  @Test
  public void testViolationAllowlisted2() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist_regexp: 'code$'
        }
        """;

    testNoWarning("eval()");
  }

  @Test
  public void testViolationAllowlisted2Ts() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist_regexp: 'file.ts$'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("file.closure.js", "eval()")));
  }

  @Test
  public void testViolationWhitelistedIgnoresRegex() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist: 'file.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("test/google3/file.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/file.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("google3/blaze-out/k8-opt/bin/file.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("bazel-out/k8-opt/bin/file.js", "eval()")));
  }

  @Test
  public void testViolationAllowlistedIgnoresRegex() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist: 'file.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("test/google3/file.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/file.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("google3/blaze-out/k8-opt/bin/file.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("bazel-out/k8-opt/bin/file.js", "eval()")));
  }

  @Test
  public void testViolationAllowlistedIgnoresRegexTs() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist: 'file.ts'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("file.closure.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("test/google3/file.closure.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/file.closure.js", "eval()")));
    testNoWarning(
        srcs(SourceFile.fromCode("google3/blaze-out/k8-opt/bin/file.closure.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("bazel-out/k8-opt/bin/file.closure.js", "eval()")));
  }

  @Test
  public void testViolationWhitelistedAndAllowlistedIgnoresRegex() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist: 'file1.js'
          allowlist: 'file2.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("test/google3/file1.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("test/google3/file2.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/file1.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/file2.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("google3/blaze-out/k8-opt/bin/file1.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("google3/blaze-out/k8-opt/bin/file2.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("bazel-out/k8-opt/bin/file1.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("bazel-out/k8-opt/bin/file2.js", "eval()")));
  }

  @Test
  public void testViolationWhitelistedIgnoresRegex_absolutePath() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist: '/file.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("/file.js", "eval()")));
  }

  @Test
  public void testViolationAllowlistedIgnoresRegex_absolutePath() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist: '/file.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("/file.js", "eval()")));
  }

  @Test
  public void testViolationWhitelistedAndAllowlistedIgnoresRegex_absolutePath() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist: '/file1.js'
          allowlist: '/file2.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("/file1.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("/file2.js", "eval()")));
  }

  @Test
  public void testViolationWhitelistedIgnoresRegex_genfiles() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist: 'file.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/genfiles/file.js", "eval()")));
  }

  @Test
  public void testViolationAllowlistedIgnoresRegex_genfiles() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          allowlist: 'file.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/genfiles/file.js", "eval()")));
  }

  @Test
  public void testViolationWhitelistedAndAllowlistedIgnoresRegex_genfiles() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          whitelist: 'file1.js'
          allowlist: 'file2.js'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/genfiles/file1.js", "eval()")));
    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/genfiles/file2.js", "eval()")));
  }

  @Test
  public void testFileOnOnlyApplyToIsChecked() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to: 'foo.js'
        }
        """;
    ImmutableList<SourceFile> inputs = ImmutableList.of(SourceFile.fromCode("foo.js", "eval()"));
    testWarning(
        srcs(inputs),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
  }

  @Test
  public void testFileOnOnlyApplyToIsCheckedTs() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to: 'foo.ts'
        }
        """;
    ImmutableList<SourceFile> inputs =
        ImmutableList.of(SourceFile.fromCode("foo.closure.js", "eval()"));
    testWarning(
        srcs(inputs),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
  }

  @Test
  public void testFileNotOnOnlyApplyToIsNotChecked() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to: 'foo.js'
        }
        """;
    testNoWarning(srcs(SourceFile.fromCode("bar.js", "eval()")));
  }

  @Test
  public void testFileOnOnlyApplyToRegexpIsChecked() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to_regexp: 'test.js$'
        }
        """;
    ImmutableList<SourceFile> input =
        ImmutableList.of(SourceFile.fromCode("foo_test.js", "eval()"));
    testWarning(
        srcs(input),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
  }

  @Test
  public void testFileOnOnlyApplyToRegexpIsCheckedTs() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to_regexp: 'test.ts$'
        }
        """;
    ImmutableList<SourceFile> input =
        ImmutableList.of(SourceFile.fromCode("foo_test.closure.js", "eval()"));
    testWarning(
        srcs(input),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
  }

  @Test
  public void testFileNotOnOnlyApplyToRegexpIsNotChecked() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to_regexp: 'test.js$'
        }
        """;
    testNoWarning(srcs(SourceFile.fromCode("bar.js", "eval()")));
  }

  @Test
  public void testFileOnOnlyApplyToIgnoresRegex() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to: 'foo/'
        }
        """;

    testWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
    testWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/genfiles/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
    testWarning(
        srcs(SourceFile.fromCode("google3/blaze-out/k8-opt/bin/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
    testWarning(
        srcs(SourceFile.fromCode("bazel-out/k8-opt/bin/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/bar/file.js", "eval()")));
  }

  @Test
  public void testFileOnOnlyApplyToIgnoresRegexTs() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to: 'foo/file.ts'
        }
        """;

    testWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/foo/file.closure.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
    testWarning(
        srcs(SourceFile.fromCode("google3/blaze-out/k8-opt/bin/foo/file.closure.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
  }

  @Test
  public void testFileOnOnlyApplyToRegexpIgnoresRegex() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to_regexp: '^foo/'
        }
        """;

    testWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
    testWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/genfiles/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
    testWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/foo/file.closure.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
    testWarning(
        srcs(SourceFile.fromCode("bazel-out/k8-opt/bin/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
    testNoWarning(srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/bar/foo/file.js", "eval()")));
  }

  @Test
  public void testOnlyApplyToMatchesRawPathFallback() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to: 'google3/foo/'
        }
        """;
    testWarning(
        srcs(SourceFile.fromCode("google3/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));

    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to_regexp: '/apps/foo'
        }
        """;
    testWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/apps/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));

    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to_regexp: '^blaze-out/.*/foo/'
        }
        """;
    testWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
  }

  @Test
  public void testOnlyApplyToWithAllowlistForGeneratedPath() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to: 'foo/'
          allowlist: 'foo/allowed.ts'
        }
        """;

    testNoWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/foo/allowed.closure.js", "eval()")));
    testWarning(
        srcs(SourceFile.fromCode("blaze-out/k8-opt/bin/foo/disallowed.closure.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
  }

  @Test
  public void testOnlyApplyToCustomRemoveRegex() {
    conformanceRemoveRegexFromPath = Optional.of(Pattern.compile("^custom-out/"));
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
          only_apply_to_regexp: '^foo/'
        }
        """;

    testWarning(
        srcs(SourceFile.fromCode("custom-out/foo/file.js", "eval()")),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: eval is not allowed"));
  }

  @Test
  public void testNoOp() {
    configuration =
        """
        requirement: {
          type: NO_OP,
          value: 'no matter',
          value: 'can be anything',
          error_message: 'Never happens'
        }
        """;
    testNoWarning("eval()");
  }

  @Test
  public void testBannedEnhance() {
    configuration =
        """
        requirement: {
          type: BANNED_ENHANCE
          value: '{some.banned.namespace}'
          value: '{another.banned.namespace}'
          error_message: 'Enhanced namespace is not allowed.'
        }
        """;
    String violationMessage =
        """
        Violation: Enhanced namespace is not allowed.
        The enhanced namespace \
        """;

    String ban1 =
        """
        /**
         * @enhance {some.banned.namespace}
         */
        """;
    testWarning(
        ban1,
        CheckConformance.CONFORMANCE_VIOLATION,
        violationMessage + "\"{some.banned.namespace}\"");

    String ban2 =
        """
        /**
         * @enhance {another.banned.namespace}
         */
        """;
    testWarning(
        ban2,
        CheckConformance.CONFORMANCE_VIOLATION,
        violationMessage + "\"{another.banned.namespace}\"");

    String allow1 =
        """
        /**
         * @enhance {some.allowed.namespace}
         */
        """;
    testNoWarning(allow1);

    String allow2 =
        """
        /**
         * @fileoverview no enhance annotation should always pass.
         */
        """;
    testNoWarning(allow2);
  }

  @Test
  public void testBannedModsRegex() {
    configuration =
        """
        requirement: {
          type: BANNED_MODS_REGEX
          value: '.+_bar$'
          error_message: 'Modding namespaces ending in _bar is NOT allowed.'
        }
        """;
    String violationMessage = "Violation: Modding namespaces ending in _bar is NOT allowed.";

    String ban =
        """
        /**
         * @mods {ns.foo_bar}
         * @modName {ns.foo_bar_baz}
         */
        """;
    testWarning(ban, CheckConformance.CONFORMANCE_VIOLATION, violationMessage);

    String allow1 =
        """
        /**
         * @mods {ns.foo}
         * @modName {ns.foo_bar}
         */
        """;
    testNoWarning(allow1);

    String allow2 =
        """
        /**
         * @fileoverview no enhance annotation should always pass.
         */
        """;
    testNoWarning(allow2);
  }

  @Test
  public void testBannedNameCall() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME_CALL
          value: 'Function'
          error_message: 'Calling Function is not allowed.'
        }
        """;

    testNoWarning("f instanceof Function");
    testWarning("new Function(str);", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedName_googProvided() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'foo.bar'
          error_message: 'foo.bar is not allowed'
          allowlist: 'SRC1'
        }
        """;

    testWarning(
        srcs(
            SourceFile.fromCode("SRC1", "goog.provide('foo.bar');"),
            SourceFile.fromCode("SRC2", "alert(foo.bar);")),
        CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(
        srcs(
            SourceFile.fromCode("SRC1", "goog.provide('foo.bar'); foo.bar = {};"),
            SourceFile.fromCode("SRC2", "alert(foo.bar);")),
        CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testInferredConstCheck() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$InferredConstCheck'
          error_message: 'Failed to infer type of constant'
        }
        """;

    testNoWarning("/** @const */ var x = 0;");
    testNoWarning("/** @const */ var x = unknown;");
    testNoWarning("const x = unknown;");

    testWarning(
        """
        /** @constructor */
        function f() {
          /** @const */ this.foo = unknown;
        }
        var x = new f();
        """,
        CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(
        """
        /** @constructor */
        function f() {}
        /** @this {f} */
        var init_f = function() {
          /** @const */ this.foo = unknown;
        };
        var x = new f();
        """,
        CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(
        """
        /** @constructor */
        function f() {}
        var init_f = function() {
          /** @const */ this.FOO = unknown;
        };
        var x = new f();
        """,
        CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(
        """
        /** @constructor */
        function f() {}
        f.prototype.init_f = function() {
          /** @const */ this.FOO = unknown;
        };
        var x = new f();
        """,
        CheckConformance.CONFORMANCE_VIOLATION);

    testNoWarning(
        """
        /** @constructor */
        function f() {}
        f.prototype.init_f = function() {
          /** @const {?} */ this.FOO = unknown;
        };
        var x = new f();
        """);

    testNoWarning(
        """
        /** @const */
        var ns = {};
        /** @const */
        ns.subns = ns.subns || {};
        """);

    // We only check @const nodes, not @final nodes.
    testNoWarning(
        """
        /** @constructor */
        function f() {
          /** @final */ this.foo = unknown;
        }
        var x = new f();
        """);
  }

  @Test
  public void testBannedCodePattern1() {
    configuration =
        """
        requirement: {
          type: BANNED_CODE_PATTERN
          value: '/** @param {string|String} a */function template(a) {a.blink}'
          error_message: 'blink is annoying'
        }
        """;

    String externs = EXTERNS + "String.prototype.blink;";

    testNoWarning(
        """
        /** @constructor */ function Foo() { this.blink = 1; }
        var foo = new Foo();
        foo.blink();
        """);

    testWarning(
        externs(externs),
        srcs("'foo'.blink;"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: blink is annoying");

    testWarning(
        externs(externs),
        srcs("'foo'.blink();"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: blink is annoying");

    testWarning(
        externs(externs),
        srcs("String('foo').blink();"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: blink is annoying");

    testWarning(
        externs(externs),
        srcs("foo.blink();"),
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION,
        """
        Possible violation: blink is annoying
        The type information available for this expression is too loose to ensure conformance.
        """);
  }

  @Test
  public void testBannedDep1() {
    configuration =
        """
        requirement: {
          type: BANNED_DEPENDENCY
          value: 'testcode'
          error_message: 'testcode is not allowed'
        }
        """;

    testWarning(
        "anything;", CheckConformance.CONFORMANCE_VIOLATION, "Violation: testcode is not allowed");
  }

  @Test
  public void testBannedDepRegexNoValue() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: BANNED_DEPENDENCY_REGEX
          error_message: 'testcode is not allowed'
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: missing value (no banned dependency regexps)
        Requirement spec:
        error_message: "testcode is not allowed"
        type: BANNED_DEPENDENCY_REGEX
        """);
  }

  @Test
  public void testBannedDepRegex() {
    configuration =
        """
        requirement: {
          type: BANNED_DEPENDENCY_REGEX
          error_message: 'testcode is not allowed'
          value: '.*test.*'
        }
        """;

    testWarning(
        "anything;", CheckConformance.CONFORMANCE_VIOLATION, "Violation: testcode is not allowed");
  }

  @Test
  public void testBannedDepRegexWithWhitelist() {
    configuration =
        """
        requirement: {
          type: BANNED_DEPENDENCY_REGEX
          error_message: 'testcode is not allowed'
          value: '.*test.*'
          whitelist_regexp: 'testcode'
        }
        """;

    testNoWarning("anything;");
  }

  @Test
  public void testBannedDepRegexWithAllowlist() {
    configuration =
        """
        requirement: {
          type: BANNED_DEPENDENCY_REGEX
          error_message: 'testcode is not allowed'
          value: '.*test.*'
          allowlist_regexp: 'testcode'
        }
        """;

    testNoWarning("anything;");
  }

  @Test
  public void testReportLooseTypeViolations() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY_WRITE
          value: 'HTMLScriptElement.prototype.textContent'
          error_message: 'Setting content of <script> is dangerous.'
          report_loose_type_violations: false
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @constructor */ function Element() {}
            /** @type {string} @implicitCast */
            Element.prototype.textContent;
            /** @constructor @extends {Element} */ function HTMLScriptElement() {}

            """;

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).textContent = 'alert(1);'"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: Setting content of <script> is dangerous.");

    testWarning(
        externs(externs),
        srcs("HTMLScriptElement.prototype.textContent = 'alert(1);'"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: Setting content of <script> is dangerous.");

    testNoWarning(externs(externs), srcs("(new Element).textContent = 'safe'"));
  }

  @Test
  public void testDontCrashOnNonConstructorWithPrototype() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY_WRITE
          value: 'Bar.prototype.method'
          error_message: 'asdf'
          report_loose_type_violations: false
        }
        """;

    testNoWarning(
        externs(
            DEFAULT_EXTERNS
                + """
                /** @constructor */
                function Bar() {}
                Bar.prototype.method = function() {};
                """),
        srcs(
            """
            function Foo() {}
            Foo.prototype.method = function() {};
            """));
  }

  private void testConformance(String src1, String src2) {
    ImmutableList<SourceFile> inputs =
        ImmutableList.of(SourceFile.fromCode("SRC1", src1), SourceFile.fromCode("SRC2", src2));
    testNoWarning(srcs(inputs));
  }

  private void testConformance(String src1, String src2, String src3) {
    ImmutableList<SourceFile> inputs =
        ImmutableList.of(
            SourceFile.fromCode("SRC1", src1),
            SourceFile.fromCode("SRC2", src2),
            SourceFile.fromCode("SRC3", src3));
    testNoWarning(srcs(inputs));
  }

  private void testConformance(String src1, String src2, DiagnosticType warning) {
    ImmutableList<SourceFile> inputs =
        ImmutableList.of(SourceFile.fromCode("SRC1", src1), SourceFile.fromCode("SRC2", src2));
    testWarning(srcs(inputs), warning(warning));
  }

  @Test
  public void testBannedPropertyWhitelist0() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          whitelist: 'SRC1'
        }
        """;

    String cDecl =
        """
        /** @constructor */
        function C() {}
        /** @type {string} */
        C.prototype.p;
        """;

    String dDecl =
        """
        /** @constructor */ function D() {}
        /** @type {string} */
        D.prototype.p;
        """;

    testConformance(cDecl, dDecl);
    String typedefDecl =
        """
        /** @typedef {{p: string}} */ let E;
        /** @const {!E} */ const value = {p: 'foo'};
        /** @type {string} */ const s = value.p;
        """;

    testConformance(cDecl, dDecl, typedefDecl);
  }

  @Test
  public void testBannedPropertyAllowlist0() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          allowlist: 'SRC1'
        }
        """;

    String cDecl =
        """
        /** @constructor */
        function C() {}
        /** @type {string} */
        C.prototype.p;
        """;

    String dDecl =
        """
        /** @constructor */ function D() {}
        /** @type {string} */
        D.prototype.p;
        """;

    testConformance(cDecl, dDecl);
  }

  @Test
  public void testBannedPropertyWhitelist1() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          whitelist: 'SRC1'
        }
        """;

    String cDecl =
        """
        /** @constructor */
        function C() {
          this.p = 'str';
        }
        """;

    String dDecl =
        """
        /** @constructor */
        function D() {
          this.p = 'str';
        }
        """;

    testConformance(cDecl, dDecl);
  }

  @Test
  public void testBannedPropertyAllowlist1() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          allowlist: 'SRC1'
        }
        """;

    String cDecl =
        """
        /** @constructor */
        function C() {
          this.p = 'str';
        }
        """;

    String dDecl =
        """
        /** @constructor */
        function D() {
          this.p = 'str';
        }
        """;

    testConformance(cDecl, dDecl);
  }

  @Test
  public void testBannedPropertyWhitelist2() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          whitelist: 'SRC1'
        }
        """;

    String declarations =
        """
        /** @constructor */ function SC() {}
        /** @constructor @extends {SC} */
        function C() {}
        /** @type {string} */
        C.prototype.p;
        /** @constructor */ function D() {}
        /** @type {string} */
        D.prototype.p;
        """;

    testConformance(declarations, "var d = new D(); d.p = 'boo';");

    testConformance(
        declarations, "var c = new C(); c.p = 'boo';", CheckConformance.CONFORMANCE_VIOLATION);

    // Accessing property through a super type is possibly a violation.
    testConformance(
        declarations,
        "var sc = new SC(); sc.p = 'boo';",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);

    testConformance(
        declarations, "var c = new C(); var foo = c.p;", CheckConformance.CONFORMANCE_VIOLATION);

    testConformance(
        declarations,
        "var c = new C(); var foo = 'x' + c.p;",
        CheckConformance.CONFORMANCE_VIOLATION);

    testConformance(
        declarations, "var c = new C(); c['p'] = 'boo';", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedPropertyAllowlist2() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          allowlist: 'SRC1'
        }
        """;

    String declarations =
        """
        /** @constructor */ function SC() {}
        /** @constructor @extends {SC} */
        function C() {}
        /** @type {string} */
        C.prototype.p;
        /** @constructor */ function D() {}
        /** @type {string} */
        D.prototype.p;
        """;

    testConformance(declarations, "var d = new D(); d.p = 'boo';");

    testConformance(
        declarations, "var c = new C(); c.p = 'boo';", CheckConformance.CONFORMANCE_VIOLATION);

    // Accessing property through a super type is possibly a violation.
    testConformance(
        declarations,
        "var sc = new SC(); sc.p = 'boo';",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);

    testConformance(
        declarations, "var c = new C(); var foo = c.p;", CheckConformance.CONFORMANCE_VIOLATION);

    testConformance(
        declarations,
        "var c = new C(); var foo = 'x' + c.p;",
        CheckConformance.CONFORMANCE_VIOLATION);

    testConformance(
        declarations, "var c = new C(); c['p'] = 'boo';", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedPropertyWhitelist3() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          whitelist: 'SRC1'
        }
        """;

    String cdecl =
        """
        /** @constructor */ function SC() {}
        /** @constructor @extends {SC} */
        function C() {}
        /** @type {string} */
        C.prototype.p;
        """;
    String ddecl =
        """
        /** @constructor @template T */ function D() {}
        /** @param {T} a */
        D.prototype.method = function(a) {
          use(a.p);
        };
        """;

    testConformance(cdecl, ddecl, CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedPropertyAllowlist3() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          allowlist: 'SRC1'
        }
        """;

    String cdecl =
        """
        /** @constructor */ function SC() {}
        /** @constructor @extends {SC} */
        function C() {}
        /** @type {string} */
        C.prototype.p;
        """;
    String ddecl =
        """
        /** @constructor @template T */ function D() {}
        /** @param {T} a */
        D.prototype.method = function(a) {
          use(a.p);
        };
        """;

    testConformance(cdecl, ddecl, CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedPropertyWhitelist4() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          whitelist: 'SRC1'
        }
        """;

    String cdecl =
        """
        /** @constructor */ function SC() {}
        /** @constructor @extends {SC} */
        function C() {}
        /** @type {string} */
        C.prototype.p;

        /**
         * @param {K} key
         * @param {V=} opt_value
         * @constructor
         * @struct
         * @template K, V
         * @private
         */
        var Entry_ = function(key, opt_value) {
          /** @const {K} */
          this.key = key;
          /** @type {V|undefined} */
          this.value = opt_value;
        };
        """;

    String ddecl =
        """
        /** @constructor @template T */ function D() {}
        /** @param {T} a */
        D.prototype.method = function(a) {
          var entry = new Entry('key');
          use(entry.value.p);
        };
        """;

    testConformance(cdecl, ddecl, CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedPropertyAllowlist4() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          allowlist: 'SRC1'
        }
        """;

    String cdecl =
        """
        /** @constructor */ function SC() {}
        /** @constructor @extends {SC} */
        function C() {}
        /** @type {string} */
        C.prototype.p;

        /**
         * @param {K} key
         * @param {V=} opt_value
         * @constructor
         * @struct
         * @template K, V
         * @private
         */
        var Entry_ = function(key, opt_value) {
          /** @const {K} */
          this.key = key;
          /** @type {V|undefined} */
          this.value = opt_value;
        };
        """;

    String ddecl =
        """
        /** @constructor @template T */ function D() {}
        /** @param {T} a */
        D.prototype.method = function(a) {
          var entry = new Entry('key');
          use(entry.value.p);
        };
        """;

    testConformance(cdecl, ddecl, CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedProperty5() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'Array.prototype.push'
          error_message: 'banned Array.prototype.push'
        }
        """;

    testWarning("[1, 2, 3].push(4);\n", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedPropertyWhitelist_recordType() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'Logger.prototype.config'
          error_message: 'Logger.config is not allowed'
          whitelist: 'SRC1'
        }
        """;

    String declaration = "class Logger { config() {} }";

    // Fine, because there is no explicit relationship between Logger & GoodRecord.
    testConformance(
        declaration,
        """
        /** @record */
        class GoodRecord {
          constructor() {
            /** @type {Function} */ this.config;
          }
        }
        """);

    // Bad, because there is a direct relationship.
    testConformance(
        "/** @implements {BadRecord} */ " + declaration,
        """
        /** @record */
        class BadRecord {
          constructor() {
            /** @type {Function} */ this.config;
          }
        }
        """,
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedPropertyAllowlist_recordType() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'Logger.prototype.config'
          error_message: 'Logger.config is not allowed'
          allowlist: 'SRC1'
        }
        """;

    String declaration = "class Logger { config() {} }";

    // Fine, because there is no explicit relationship between Logger & GoodRecord.
    testConformance(
        declaration,
        """
        /** @record */
        class GoodRecord {
          constructor() {
            /** @type {Function} */ this.config;
          }
        }
        """);

    // Bad, because there is a direct relationship.
    testConformance(
        "/** @implements {BadRecord} */ " + declaration,
        """
        /** @record */
        class BadRecord {
          constructor() {
            /** @type {Function} */ this.config;
          }
        }
        """,
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedPropertyWhitelist_namespacedType() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'ns.C.prototype.p'
          error_message: 'ns.C.p is not allowed'
          whitelist: 'SRC1'
        }
        """;

    String declarations =
        """
        /** @const */
        var ns = {};
        /** @constructor */ function SC() {}
        /** @constructor @extends {SC} */
        ns.C = function() {}
        /** @type {string} */
        ns.C.prototype.p;
        /** @constructor */ function D() {}
        /** @type {string} */
        D.prototype.p;
        """;

    testConformance(declarations, "var d = new D(); d.p = 'boo';");

    testConformance(
        declarations, "var c = new ns.C(); c.p = 'boo';", CheckConformance.CONFORMANCE_VIOLATION);

    testConformance(
        declarations,
        "var c = new SC(); c.p = 'boo';",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedPropertyAllowlist_namespacedType() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'ns.C.prototype.p'
          error_message: 'ns.C.p is not allowed'
          allowlist: 'SRC1'
        }
        """;

    String declarations =
        """
        /** @const */
        var ns = {};
        /** @constructor */ function SC() {}
        /** @constructor @extends {SC} */
        ns.C = function() {}
        /** @type {string} */
        ns.C.prototype.p;
        /** @constructor */ function D() {}
        /** @type {string} */
        D.prototype.p;
        """;

    testConformance(declarations, "var d = new D(); d.p = 'boo';");

    testConformance(
        declarations, "var c = new ns.C(); c.p = 'boo';", CheckConformance.CONFORMANCE_VIOLATION);

    testConformance(
        declarations,
        "var c = new SC(); c.p = 'boo';",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedPropertyWhitelist_bundledNamespacedType() {
    disableRewriteClosureCode();

    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'test.bns.BC.prototype.p'
          error_message: 'test.bns.BC.p is not allowed'
          whitelist: 'SRC1'
        }
        """;

    String declarations =
        """
        /** @fileoverview @typeSummary */
        goog.loadModule(function(exports) {
        goog.module('test.bns');
        /** @constructor */ function SBC() {}
        exports.SBC = SBC;
        /** @constructor @extends {SBC} */
        BC = function() {}
        /** @type {string} */
        BC.prototype.p;
        exports.BC = BC;
        /** @constructor */ function D() {}
        exports.D = D;
        /** @type {string} */
        D.prototype.p;
        return exports;
        });
        """;

    testConformance(
        declarations,
        """
        goog.module('test');
        const {D} = goog.require('test.bns');
        var d = new D();
        d.p = 'boo';
        """);

    // This case should be a certain violation, but the compiler cannot figure out that the imported
    // type is the same as the one found from the type registry.
    testConformance(
        declarations,
        """
        goog.module('test');
        const {BC} = goog.require('test.bns');
        var bc = new BC();
        bc.p = 'boo';
        """,
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);

    testConformance(
        declarations,
        """
        goog.module('test');
        const bns = goog.require('test.bns');
        var bc = new bns.SBC();
        bc.p = 'boo';
        """,
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedPropertyAllowlist_bundledNamespacedType() {
    disableRewriteClosureCode();

    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'test.bns.BC.prototype.p'
          error_message: 'test.bns.BC.p is not allowed'
          allowlist: 'SRC1'
        }
        """;

    String declarations =
        """
        /** @fileoverview @typeSummary */
        goog.loadModule(function(exports) {
        goog.module('test.bns');
        /** @constructor */ function SBC() {}
        exports.SBC = SBC;
        /** @constructor @extends {SBC} */
        BC = function() {}
        /** @type {string} */
        BC.prototype.p;
        exports.BC = BC;
        /** @constructor */ function D() {}
        exports.D = D;
        /** @type {string} */
        D.prototype.p;
        return exports;
        });
        """;

    testConformance(
        declarations,
        """
        goog.module('test');
        const {D} = goog.require('test.bns');
        var d = new D();
        d.p = 'boo';
        """);

    // This case should be a certain violation, but the compiler cannot figure out that the imported
    // type is the same as the one found from the type registry.
    testConformance(
        declarations,
        """
        goog.module('test');
        const {BC} = goog.require('test.bns');
        var bc = new BC();
        bc.p = 'boo';
        """,
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);

    testConformance(
        declarations,
        """
        goog.module('test');
        const bns = goog.require('test.bns');
        var bc = new bns.SBC();
        bc.p = 'boo';
        """,
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testBannedPropertyWhitelist_destructuring() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          whitelist: 'SRC1'
        }
        """;

    String declarations =
        """
        /** @constructor */
        var C = function() {}
        /** @type {string} */
        C.prototype.p;
        /** @type {number} */
        C.prototype.m
        """;

    testConformance(declarations, "var {m} = new C();");

    testConformance(declarations, "var {p} = new C();", CheckConformance.CONFORMANCE_VIOLATION);

    testConformance(
        declarations, "var {['p']: x} = new C();", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedPropertyAllowlist_destructuring() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'C.p is not allowed'
          allowlist: 'SRC1'
        }
        """;

    String declarations =
        """
        /** @constructor */
        var C = function() {}
        /** @type {string} */
        C.prototype.p;
        /** @type {number} */
        C.prototype.m
        """;

    testConformance(declarations, "var {m} = new C();");

    testConformance(declarations, "var {p} = new C();", CheckConformance.CONFORMANCE_VIOLATION);

    testConformance(
        declarations, "var {['p']: x} = new C();", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedPropertyWrite() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY_WRITE
          value: 'C.prototype.p'
          error_message: 'Assignment to C.p is not allowed'
        }
        """;

    String declarations =
        """
        /** @constructor */ function C() {}
        /** @type {string} */
        C.prototype.p;
        /** @constructor */ function D() {}
        /** @type {string} */
        D.prototype.p;
        """;

    testNoWarning(declarations + "var d = new D(); d.p = 'boo';");

    testWarning(
        declarations + "var c = new C(); c.p = 'boo';", CheckConformance.CONFORMANCE_VIOLATION);

    testNoWarning(declarations + "var c = new C(); var foo = c.p;");

    testNoWarning(declarations + "var c = new C(); var foo = 'x' + c.p;");

    testWarning(
        declarations + "var c = new C(); c['p'] = 'boo';", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedPropertyWriteExtern() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY_WRITE
          value: 'Element.prototype.innerHTML'
          error_message: 'Assignment to Element.innerHTML is not allowed'
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @constructor */ function Element() {}
            /** @type {string} @implicitCast */
            Element.prototype.innerHTML;
            """;

    testWarning(
        externs(externs),
        srcs("var e = new Element(); e.innerHTML = '<boo>';"),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(externs),
        srcs("var e = new Element(); e.innerHTML = 'foo';"),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(externs),
        srcs("var e = new Element(); e['innerHTML'] = 'foo';"),
        warning(CheckConformance.CONFORMANCE_VIOLATION));
  }

  @Test
  public void testBannedPropertyNonConstantWrite() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY_NON_CONSTANT_WRITE
          value: 'C.prototype.p'
          error_message: 'Assignment of a non-constant value to C.p is not allowed'
        }
        """;

    String declarations =
        """
        /** @constructor */ function C() {}
        /** @type {string} */
        C.prototype.p;
        """;

    testNoWarning(declarations + "var c = new C(); c.p = 'boo';");
    testNoWarning(declarations + "var c = new C(); c.p = 'foo' + 'bar';");

    testWarning(
        declarations + "var boo = 'boo'; var c = new C(); c.p = boo;",
        CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedPropertyRead() {
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY_READ
          value: 'C.prototype.p'
          error_message: 'Use of C.p is not allowed'
        }
        """;

    String declarations =
        """
        /** @constructor */ function C() {}
        /** @type {string} */
        C.prototype.p;
        /** @constructor */ function D() {}
        /** @type {string} */
        D.prototype.p;
        function use(a) {};
        """;

    testNoWarning(declarations + "var d = new D(); d.p = 'boo';");

    testNoWarning(declarations + "var c = new C(); c.p = 'boo';");

    testWarning(
        declarations + "var c = new C(); use(c.p);", CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(
        declarations + "var c = new C(); var foo = c.p;", CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(
        declarations + "var c = new C(); var foo = 'x' + c.p;",
        CheckConformance.CONFORMANCE_VIOLATION);

    testNoWarning(declarations + "var c = new C(); c['p'] = 'boo';");

    testWarning(
        declarations + "var c = new C(); use(c['p']);", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedStringRegexMissingValues() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: BANNED_STRING_REGEX
          error_message: 'Empty string not allowed'
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: missing value
        Requirement spec:
        error_message: "Empty string not allowed"
        type: BANNED_STRING_REGEX
        """);
  }

  @Test
  public void testBannedStringRegexEmpty() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: BANNED_STRING_REGEX
          value: ' '
          error_message: 'Empty string not allowed'
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: empty strings or whitespace are not allowed
        Requirement spec:
        error_message: "Empty string not allowed"
        type: BANNED_STRING_REGEX
        value: " "
        """);
  }

  @Test
  public void testBannedStringRegexMultipleValuesWithEmpty() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: BANNED_STRING_REGEX
          value: 'things'
          value: ' '
          error_message: 'Empty string not allowed'
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: empty strings or whitespace are not allowed
        Requirement spec:
        error_message: "Empty string not allowed"
        type: BANNED_STRING_REGEX
        value: "things"
        value: " "
        """);
  }

  @Test
  public void testBannedStringRegex1() {
    configuration =
        """
        requirement: {
          type: BANNED_STRING_REGEX
          value: '.*some-attr.*'
          error_message: 'Empty string not allowed'
        }
        """;

    String declarations = "let dom = '<div>sample dom template content</div>';";

    testNoWarning(declarations);

    testWarning(
        declarations + "let moredom = '<p some-attr=\"testval\">reflected!</p>';",
        CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedStringRegex2() {
    configuration =
        """
        requirement: {
          type: BANNED_STRING_REGEX
          value: '.*things.*'
          value: 'stuff.*'
          error_message: 'Empty string not allowed'
        }
        """;

    String code =
        """
        /** @constructor */
        function Base() {}; Base.prototype.m;
        /** @constructor @extends {Base} */
        function Sub() {}
        """;
    String stuff = "var b = 'stuff and what not';\n";
    String things = "var s = 'special things';\n";

    testNoWarning(code);

    testWarning(code + stuff, CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(code + things, CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedStringRegexExactMatch() {
    configuration =
        """
        requirement: {
          type: BANNED_STRING_REGEX
          value: 'stuff'
          error_message: 'Empty string not allowed'
        }
        """;

    String code =
        """
        /** @constructor */
        function Base() {}; Base.prototype.m;
        /** @constructor @extends {Base} */
        function Sub() {}
        """;
    String noMatch = "var b = ' stuff ';\n";
    String shouldMatch = "var s = 'stuff';\n";

    testNoWarning(code + noMatch);

    testWarning(code + shouldMatch, CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBannedStringTemplateLiteral1() {
    configuration =
        """
        requirement: {
          type: BANNED_STRING_REGEX
          value: '.*good'
          error_message: 'Empty string not allowed'
        }
        """;

    String code =
        """
        /** @constructor */
        function Base() {}; Base.prototype.m;
        /** @constructor @extends {Base} */
        function Sub() {}
        """;
    String noMatch = "var b = `cheesy goodness`;\n";
    String shouldMatch = "var b = `cheesy good`;\n";

    testNoWarning(code + noMatch);

    testWarning(code + shouldMatch, CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testRestrictedCall1() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_METHOD_CALL
          value: 'C.prototype.m:function(number)'
          error_message: 'm method param must be number'
        }
        """;

    String code =
        """
        /** @constructor */ function C() {}
        /** @param {*} a */
        C.prototype.m = function(a){}
        """;

    testNoWarning(code + "new C().m(1);");

    testWarning(code + "new C().m('str');", CheckConformance.CONFORMANCE_VIOLATION);

    testNoWarning(code + "new C().m.call(new C(), 1);");

    testWarning(code + "new C().m.call(new C(), 'str');", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testRestrictedCall2() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_NAME_CALL
          value: 'C.m:function(number)'
          error_message: 'C.m method param must be number'
        }
        """;

    String code =
        """
        /** @constructor */ function C() {}
        /** @param {*} a */
        C.m = function(a){}
        """;

    testNoWarning(code + "C.m(1);");

    testWarning(code + "C.m('str');", CheckConformance.CONFORMANCE_VIOLATION);

    testNoWarning(code + "C.m.call(C, 1);");

    testWarning(code + "C.m.call(C, 'str');", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testRestrictedCall3() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_NAME_CALL
          value: 'C:function(number)'
          error_message: 'C method must be number'
        }
        """;

    String code = "/** @constructor @param {...*} a */ function C(a) {}\n";

    testNoWarning(code + "new C(1);");

    testWarning(code + "new C('str');", CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(code + "new C(1, 1);", CheckConformance.CONFORMANCE_VIOLATION);

    testWarning(code + "new C();", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testRestrictedCall4() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_NAME_CALL
          value: 'C:function(number)'
          error_message: 'C method must be number'
        }
        """;

    String code = "/** @constructor @param {...*} a */ function C(a) {}\n";

    testNoWarning(externs(EXTERNS + "goog.inherits;"), srcs(code + "goog.inherits(A, C);"));
  }

  @Test
  public void testRestrictedMethodCallThisType() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_METHOD_CALL
          value: 'Base.prototype.m:function(this:Sub,number)'
          error_message: 'Only call m on the subclass'
        }
        """;

    String code =
        """
        /** @constructor */
        function Base() {}; Base.prototype.m;
        /** @constructor @extends {Base} */
        function Sub() {}
        var b = new Base();
        var s = new Sub();
        var maybeB = cond ? new Base() : null;
        var maybeS = cond ? new Sub() : null;
        """;

    testWarning(code + "b.m(1)", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "maybeB.m(1)", CheckConformance.CONFORMANCE_VIOLATION);
    testNoWarning(code + "s.m(1)");
    testNoWarning(code + "maybeS.m(1)");
  }

  @Test
  public void testRestrictedMethodCallUsingCallThisType() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_METHOD_CALL
          value: 'Base.prototype.m:function(this:Sub,number)'
          error_message: 'Only call m on the subclass'
        }
        """;

    String code =
        """
        /** @constructor */
        function Base() {}; Base.prototype.m;
        /** @constructor @extends {Base} */
        function Sub() {}
        var b = new Base();
        var s = new Sub();
        var maybeB = cond ? new Base() : null;
        var maybeS = cond ? new Sub() : null;
        """;

    testWarning(code + "b.m.call(b, 1)", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "b.m.call(maybeB, 1)", CheckConformance.CONFORMANCE_VIOLATION);
    testNoWarning(code + "b.m.call(s, 1)");
    testNoWarning(code + "b.m.call(maybeS, 1)");
  }

  @Test
  public void testRestrictedNameCallThisTypeWithTypeCheckDisabled() {
    disableTypeCheck();
    configuration =
        """
        requirement: {
          type: RESTRICTED_NAME_CALL
          value: 'C.m:function(this:Object,number)'
          error_message: 'Only call C.m on an Object'
        }
        """;

    String code =
        """
        var C = {};
        C.m = function(a) {};
        """;

    testWarning(code + "C.m(1);", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "C.m.call(C, 1);", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testRestrictedMethodCallThisTypeMissingThisArgInCall() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_METHOD_CALL
          value: 'Base.prototype.m:function(this:Sub)'
          error_message: 'Only call m on the subclass'
        }
        """;

    String code =
        """
        /** @constructor */
        function Base() {}
        Base.prototype.m = function() {};
        /** @constructor @extends {Base} */
        function Sub() {}
        var b = new Base();
        var s = new Sub();
        """;

    testNoWarning(code + "b.m.call(s);");
    testWarning(code + "b.m.call();", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "b.m?.call();", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(
        code + "var args = [s]; b.m.call(...args);", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testRestrictedNameCallThisTypeWithoutReceiver() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_NAME_CALL
          value: 'f:function(this:Sub)'
          error_message: 'Only call f on the subclass'
        }
        """;

    String code =
        """
        /** @constructor */
        function Sub() {}
        function f() {}
        """;

    testNoWarning(code + "f.call(new Sub());");
    testWarning(code + "f();", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "f?.();", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "f.call();", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testRestrictedPropertyWrite() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_PROPERTY_WRITE
          value: 'Base.prototype.x:number'
          error_message: 'Only assign number'
        }
        """;

    String code =
        """
        /** @constructor */
        function Base() {}; Base.prototype.x;
        var b = new Base();
        """;

    testWarning(code + "b.x = 'a'", CheckConformance.CONFORMANCE_VIOLATION);
    testNoWarning(code + "b.x = 1");
    testNoWarning(code + "var a = {}; a.x = 'a'");
    testWarning(
        code + "/** @type {?} */ var a = {}; a.x = 'a'",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
    testWarning(
        code + "/** @type {*} */ var a = {}; a.x = 'a'",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testCustom1() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: CUSTOM
          error_message: 'placeholder'
        }
        """;

    testError(
        "anything;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: missing java_class
        Requirement spec:
        error_message: "placeholder"
        type: CUSTOM
        """);
  }

  @Test
  public void testCustomBanForOf() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanForOf'
          error_message: 'BanForOf Message'
        }
        """;

    testWarning(
        "for (var x of y) { var z = x; }",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanForOf Message");
  }

  @Test
  public void testCustomRestrictThrow1() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanThrowOfNonErrorTypes'
          error_message: 'BanThrowOfNonErrorTypes Message'
        }
        """;

    testWarning(
        "throw 'blah';",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanThrowOfNonErrorTypes Message");
  }

  @Test
  public void testCustomRestrictThrow2() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanThrowOfNonErrorTypes'
          error_message: 'BanThrowOfNonErrorTypes Message'
        }
        """;

    testNoWarning("throw new Error('test');");
  }

  @Test
  public void testCustomRestrictThrow3() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanThrowOfNonErrorTypes'
          error_message: 'BanThrowOfNonErrorTypes Message'
        }
        """;

    testNoWarning(
        """
        /** @param {*} x */
        function f(x) {
          throw x;
        }
        """);
  }

  @Test
  public void testCustomRestrictThrow4() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanThrowOfNonErrorTypes'
          error_message: 'BanThrowOfNonErrorTypes Message'
        }
        """;

    testNoWarning(
        """
        /** @constructor @extends {Error} */
        function MyError() {}
        /** @param {*} x */
        function f(x) {
          if (x instanceof MyError) {
          } else {
            throw x;
          }
        }
        """);
  }

  @Test
  public void testCustomBanUnknownThis1() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnknownThis'
          error_message: 'BanUnknownThis Message'
        }
        """;

    testWarning(
        "function f() {alert(this);}",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanUnknownThis Message");
  }

  // TODO(johnlenz): add a unit test for templated "this" values.

  @Test
  public void testCustomBanUnknownThis2() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnknownThis'
          error_message: 'BanUnknownThis Message'
        }
        """;

    testNoWarning("/** @constructor */ function C() {alert(this);}");
  }

  @Test
  public void testCustomBanUnknownThis3() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnknownThis'
          error_message: 'BanUnknownThis Message'
        }
        """;

    testNoWarning("function f() {alert(/** @type {Error} */(this));}");
  }

  @Test
  public void testCustomBanUnknownThis_castAllowedWithTypeInferenceOnly() {
    ConformanceConfig config =
        ConformanceConfig.newBuilder()
            .addRequirement(
                Requirement.newBuilder()
                    .setType(Requirement.Type.CUSTOM)
                    .setJavaClass("com.google.javascript.jscomp.ConformanceRules$BanUnknownThis")
                    .setErrorMessage("BanUnknownThis Message"))
            .build();

    CompilerOptions options = new CompilerOptions();
    options.setCheckTypes(false);
    options.setInferTypes(true);
    options.setConformanceConfigs(ImmutableList.of(config));

    Compiler castedCompiler = new Compiler();
    Result castedResult =
        castedCompiler.compile(
            ImmutableList.of(),
            ImmutableList.of(
                SourceFile.fromCode(
                    "input.js", "function f() { return /** @type {?} */ (this); }")),
            options);
    assertThat(castedResult.success).isTrue();
    assertThat(castedCompiler.hasTypeInferenceRun()).isTrue();
    assertThat(castedCompiler.hasTypeCheckingRun()).isFalse();
    assertThat(castedResult.warnings).isEmpty();

    Compiler uncastCompiler = new Compiler();
    Result uncastResult =
        uncastCompiler.compile(
            ImmutableList.of(),
            ImmutableList.of(SourceFile.fromCode("input.js", "function f() { return this; }")),
            options);
    assertThat(uncastResult.success).isTrue();
    assertThat(uncastCompiler.hasTypeInferenceRun()).isTrue();
    assertThat(uncastCompiler.hasTypeCheckingRun()).isFalse();
    assertThat(uncastResult.warnings).hasSize(1);
    assertThat(uncastResult.warnings.get(0).type())
        .isEqualTo(CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testCustomBanUnknownThis_allowsClosurePrimitiveAssert() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnknownThis'
          error_message: 'BanUnknownThis Message'
        }
        """;

    String assertInstanceof =
        """
        /** @const */ var asserts = {};
        /**
         * @param {?} value The value to check.
         * @param {function(new: T, ...)} type A user-defined constructor.
         * @return {T}
         * @template T
         * @closurePrimitive {asserts.matchesReturn}
         */
        asserts.assertInstanceof = function(value, type) {
          return value;
        };
        """;

    testNoWarning(assertInstanceof + "function f() {asserts.assertInstanceof(this, Error);}");
  }

  @Test
  public void testCustomBanUnknownThis_allowsGoogAssert() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnknownThis'
          error_message: 'BanUnknownThis Message'
        }
        """;

    testNoWarning("function f() {goog.asserts.assertInstanceof(this, Error);}");
  }

  @Test
  public void testCustomBanUnknownThis_allowsTs() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnknownThis'
          error_message: 'BanUnknownThis Message'
        }
        """;

    testNoWarning(srcs(SourceFile.fromCode("file.closure.js", "function f() {alert(this);}")));
  }

  private static String config(String rule, String message, String... fields) {
    String result =
        """
        requirement: {
          type: CUSTOM
          java_class: 'RULE'
        """
            .replace("RULE", rule);
    for (String field : fields) {
      result += field;
    }
    result +=
        """
          error_message: 'MESSAGE'
        }
        """
            .replace("MESSAGE", message);
    return result;
  }

  private static String rule(String rule) {
    return "com.google.javascript.jscomp.ConformanceRules$" + rule;
  }

  private static String value(String value) {
    return "  value: '" + value + "'\n";
  }

  @Test
  public void testBanUnknownDirectThisPropsReferences_implicitUnknownOnEs5Constructor_warn() {
    configuration = config(rule("BanUnknownDirectThisPropsReferences"), "My rule message");

    testWarning(
        """
        /** @constructor */
        function f() {}
        f.prototype.prop;
        f.prototype.method = function() { alert(this.prop); };
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message");
  }

  @Test
  public void testBanUnknownDirectThisPropsReferences_explicitUnknownOnEs5Constructor_ok() {
    configuration = config(rule("BanUnknownDirectThisPropsReferences"), "My rule message");

    testNoWarning(
        """
        /** @constructor */
        function f() {};
        /** @type {?} */
        f.prototype.prop;
        f.prototype.method = function() { alert(this.prop); }
        """);
  }

  @Test
  public void testBanUnknownDirectThisPropsReferences_implicitUnknownOnEs6Class_warn() {
    configuration = config(rule("BanUnknownDirectThisPropsReferences"), "My rule message");

    testWarning(
        """
        class F {
          constructor() {
            this.prop;
          }
          method() {
            alert(this.prop);
          }
        }
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message");
  }

  @Test
  public void testBanUnknownDirectThisPropsReferences_explicitUnknownOnEs6Class_ok() {
    configuration = config(rule("BanUnknownDirectThisPropsReferences"), "My rule message");

    testNoWarning(
        """
        class F {
          constructor() {
            /** @type {?} */
            this.prop;
          }
          method() {
            alert(this.prop);
          }
        }
        """);
  }

  @Test
  public void testBanUnknownDirectThisPropsReferences_castAllowedWithTypeInferenceOnly() {
    ConformanceConfig config =
        ConformanceConfig.newBuilder()
            .addRequirement(
                Requirement.newBuilder()
                    .setType(Requirement.Type.CUSTOM)
                    .setJavaClass(
                        "com.google.javascript.jscomp.ConformanceRules$BanUnknownDirectThisPropsReferences")
                    .setErrorMessage("My rule message"))
            .build();

    CompilerOptions options = new CompilerOptions();
    options.setCheckTypes(false);
    options.setInferTypes(true);
    options.setConformanceConfigs(ImmutableList.of(config));

    Compiler castedCompiler = new Compiler();
    Result castedResult =
        castedCompiler.compile(
            ImmutableList.of(),
            ImmutableList.of(
                SourceFile.fromCode(
                    "input.js",
                    """
                    class F {
                      constructor() {
                        this.prop;
                      }
                      method() {
                        return /** @type {!Array<string>} */ (this.prop);
                      }
                    }
                    """)),
            options);
    assertThat(castedResult.success).isTrue();
    assertThat(castedCompiler.hasTypeInferenceRun()).isTrue();
    assertThat(castedCompiler.hasTypeCheckingRun()).isFalse();
    assertThat(castedResult.warnings).isEmpty();

    Compiler uncastCompiler = new Compiler();
    Result uncastResult =
        uncastCompiler.compile(
            ImmutableList.of(),
            ImmutableList.of(
                SourceFile.fromCode(
                    "input.js",
                    """
                    class F {
                      constructor() {
                        this.prop;
                      }
                      method() {
                        return this.prop;
                      }
                    }
                    """)),
            options);
    assertThat(uncastResult.success).isTrue();
    assertThat(uncastCompiler.hasTypeInferenceRun()).isTrue();
    assertThat(uncastCompiler.hasTypeCheckingRun()).isFalse();
    assertThat(uncastResult.warnings).hasSize(1);
    assertThat(uncastResult.warnings.get(0).type())
        .isEqualTo(CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testBanUnknownDirectThisPropsReferences_implicitUnknownOnClassField_warn() {
    configuration = config(rule("BanUnknownDirectThisPropsReferences"), "My rule message");
    // TODO(b/192088118): need to fix so test gives warning for implicit field reference
    testNoWarning(
        """
        class F {
          prop;
          method() {
            alert(this.prop);
          }
        }
        """);
  }

  @Test
  public void testBanUnknownDirectThisPropsReferences_explicitUnknownOnClassField_ok() {
    configuration = config(rule("BanUnknownDirectThisPropsReferences"), "My rule message");

    testNoWarning(
        """
        class F {
          /** @type {?} */
          prop = 2;
          method() {
            alert(this.prop);
          }
        }
        """);
  }

  @Test
  public void testBanUnknownDirectThisPropsReferences_inferredNotUnknown_ok() {
    configuration = config(rule("BanUnknownDirectThisPropsReferences"), "My rule message");

    testNoWarning(
        """
        class F {
          constructor() {
            this.prop = 42;
          }
          method() {
            alert(this.prop);
          }
        }
        """);
  }

  @Test
  public void testBanUnknownDirectThisPropsReferences_implicitUnknownAssignedButNotUsed_ok() {
    configuration = config(rule("BanUnknownDirectThisPropsReferences"), "My rule message");

    testNoWarning(
        """
        /** @constructor */
        function f() {}
        f.prototype.prop;
        f.prototype.method = function() { this.prop = foo; };
        """);
  }

  @Test
  public void testCustomBanUnknownProp1() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testWarning(
        """
        /** @constructor */ function f() {}; f.prototype.prop;
        f.prototype.method = function() { alert(this.prop); }
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message\nThe property \"prop\" on type \"f\"");
  }

  @Test
  public void testCustomBanUnknownProp_templateUnion() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testSame(
        """
        /** @record @template T */
        class X {
          constructor() {
            /** @type {T|!Array<T>} */ this.x;
            f(this.x);
          }
        }

        /**
         * @param {T|!Array<T>} value
         * @template T
         */
        function f(value) {}
        """);
  }

  @Test
  public void testCustomBanUnknownProp1_es6Class() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testWarning(
        """
        class F {
          constructor() {
            this.prop;
          }
        }

        alert(new F().prop);
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message\nThe property \"prop\" on type \"F\"");
  }

  @Test
  public void testCustomBanUnknownProp2() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    String js =
        """
        Object.prototype.foobar;
         /** @param {ObjectWithNoProps} a */
        function f(a) { alert(a.foobar); };
        """;

    testWarning(
        js,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message\nThe property \"foobar\" on type \"(ObjectWithNoProps|null)\"");
  }

  @Test
  public void testCustomBanUnknownProp3() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testNoWarning(
        """
        /** @constructor */ function f() {}
        f.prototype.method = function() { this.prop = foo; };
        """);
  }

  @Test
  public void testCustomBanUnknownProp4() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testNoWarning(
        """
        /** @constructor */ function f() { /** @type {?} */ this.prop = null; };
        f.prototype.method = function() { alert(this.prop); }
        """);
  }

  @Test
  public void testCustomBanUnknownProp5() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testWarning(
        """
        /** @typedef {?} */ var Unk;
        /** @constructor */ function f() { /** @type {?Unk} */ this.prop = null; };
        f.prototype.method = function() { alert(this.prop); }
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message\nThe property \"prop\" on type \"f\"");
  }

  @Test
  public void testCustomBanUnknownProp6() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testWarning(
        """
        goog.module('example');
        /** @constructor */ function f() { this.prop; };
        f.prototype.method = function() { alert(this.prop); }
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message\nThe property \"prop\" on type \"f\"");
  }

  @Test
  public void testCustomBanUnknownProp7() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testNoWarning(
        """
        /** @constructor */
        function Foo() {
          /** @type {!Object<number, number>} */
          this.prop;
        }
        function f(/** !Foo */ x) {
          return x.prop[1] + 123;
        }
        """);
  }

  @Test
  public void testCustomBanUnknownProp_getPropInVoidOperatorDoesntCauseSpuriousWarning() {
    // See b/112072360
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testNoWarning(
        """
        /** @constructor */
        function Foo() {
          /** @type {!Object<number, number>} */
          this.prop;
        }
        const foo = new Foo();
        const f = () => void foo.prop;
        """);
  }

  @Test
  public void testCustomBanUnknownProp_getPropInDestructuringDoesntCauseSpuriousWarning() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));
    test(
        externs("var unknownItem;"),
        srcs(
            """
            /** @constructor */
            function Foo() {}
            const foo = new Foo();
            // note that `foo.prop` is unknown here, but we don't warn because it's not being
            // used
            [foo.prop] = unknownItem;
            """));
  }

  @Test
  public void testCustomBanUnknownProp_unionUndefined() {
    configuration = config(rule("BanUnknownTypedClassPropsReferences"), "My rule message");

    testNoWarning(
        """
        /** @constructor */
        function Foo() {}
        if (false) {
          /** @type {(null|?)} */
          Foo.prototype.prop;
        }
        function f() {
          return new Foo().prop;
        }
        """);
  }

  @Test
  public void testSimpleExtends() {
    baseConfiguration =
        """
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"

          value: "goog.Promise.all"
        }
        """;
    extendingConfiguration =
        """
        requirement: {
          extends: 'gws:goog.Promise.X'
        }
        """;

    testWarning(
        """
        goog.Promise.all();
        """,
        CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testSimpleExtends_withAllowlist() {
    baseConfiguration =
        """
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"

          value: "goog.Promise.all"
        }
        """;
    extendingConfiguration =
        """
        requirement: {
          extends: 'gws:goog.Promise.X'
          allowlist: "testcode"
        }
        """;

    // respects the allowlist in the extending config and does not warn
    testNoWarning(
        """
        goog.Promise.all();
        """);
  }

  @Test
  public void testSimpleExtends_withAllowlistRegexp() {
    baseConfiguration =
        """
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"

          value: "goog.Promise.all"
        }
        """;
    extendingConfiguration =
        """
        requirement: {
          extends: 'gws:goog.Promise.X'
          allowlist_regexp: "code$"
        }
        """;

    // respects the allowlist_regexp in the extending config and does not warn
    testNoWarning(
        """
        goog.Promise.all();
        """);
  }

  @Test
  public void testSimpleExtends_withErrorMessage() {
    baseConfiguration =
        """
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"
          value: "goog.Promise.all"
        }
        """;
    extendingConfiguration =
        """
        requirement: {
          extends: 'gws:goog.Promise.X'
          error_message: "Contact gws-team@ for questions."
        }
        """;

    testWarning(
        """
        goog.Promise.all();
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"
            + " Contact gws-team@ for questions.");
  }

  @Test
  public void testSimpleExtends_missingRootErrorMessage_reportsInvalidRequirementSpec() {
    allowSourcelessWarnings();
    baseConfiguration =
        """
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          value: "goog.Promise.all"
        }
        """;
    extendingConfiguration =
        """
        requirement: {
          extends: 'gws:goog.Promise.X'
          error_message: "Contact gws-team@ for questions."
        }
        """;

    testError(
        """
        goog.Promise.all();
        """,
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: missing message
        Requirement spec:
        type: BANNED_NAME
        value: "goog.Promise.all"
        rule_id: "gws:goog.Promise.X"
        """);
  }

  @Test
  public void testRequirementHasBothRuleIdAndExtends_reportsInvalidRequirementSpec() {
    allowSourcelessWarnings();
    baseConfiguration =
        """
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"

          value: "goog.Promise.all"
        }
        """;
    // has both rule_id and extends fields set
    extendingConfiguration =
        """
        requirement: {
          rule_id: "extends:gws:goog.Promise.X"
          extends: 'gws:goog.Promise.X'
        }
        """;

    testError(
        """
        goog.Promise.all();
        """,
        CheckConformance.INVALID_REQUIREMENT_SPEC);
  }

  @Test
  public void testMissingBehaviorInLibraryLevelReportingMode() {
    // the conformance reporting mode is RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG, i.e.
    // as if the CheckJS action is being run.
    reportingMode = ConformanceReportingMode.RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    baseConfiguration =
        """
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"
          value: "goog.Promise.all"
        }
        """;
    testWarning(
        """
        goog.Promise.all();
        """,
        CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void
      testSimpleExtends_disallowsOverridingLibraryLevelBehaviorToADifferentValue_inLibraryLevelConformanceMode() {
    // the conformance reporting mode is RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG, i.e.
    // as if the CheckJS action is being run.
    reportingMode = ConformanceReportingMode.RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    baseConfiguration =
        """
        library_level_non_allowlisted_conformance_violations_behavior: REPORT_AS_BUILD_ERROR
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"

          value: "goog.Promise.all"
        }
        """;
    extendingConfiguration =
        """
        # tries to override the library-level behavior, not allowed
        library_level_non_allowlisted_conformance_violations_behavior: RECORD_ONLY
        requirement: {
          extends: 'gws:goog.Promise.X'
        }
        """;

    testError(
        """
        goog.Promise.all();
        """,
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: extending rule's config may not specify a different value of 'library_level_non_allowlisted_conformance_violations_behavior' than the base rule's config. Skipping all conformance checks.\nRequirement spec:\nextends: "gws:goog.Promise.X"
        """);
  }

  @Test
  public void testSimpleExtends_allowsOverridingLibraryLevelBehaviorWhenBaseRuleHasNoBehavior() {
    // the conformance reporting mode is RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG, i.e.
    // as if the CheckJS action is being run.
    reportingMode = ConformanceReportingMode.RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    baseConfiguration =
        """
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"

          value: "goog.Promise.all"
        }
        """;
    extendingConfiguration =
        """
        library_level_non_allowlisted_conformance_violations_behavior: REPORT_AS_BUILD_ERROR
        requirement: {
          extends: 'gws:goog.Promise.X'
        }
        """;

    testWarning(
        """
        goog.Promise.all();
        """,
        CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testSimpleExtends_appliesLibraryLevelBehaviorThatIsSpecified() {
    reportingMode = ConformanceReportingMode.RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    baseConfiguration =
        """
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"

          value: "goog.Promise.all"
        }
        """;
    extendingConfiguration =
        """
        library_level_non_allowlisted_conformance_violations_behavior: RECORD_ONLY
        requirement: {
          extends: 'gws:goog.Promise.X'
        }
        """;

    // respects the library-level behavior in the extending config and does not warn
    testNoWarning(
        """
        goog.Promise.all();
        """);
  }

  @Test
  public void
      testSimpleExtends_appliesLibraryLevelBehaviorThatIsSpecified_recordOnlyInBaseConfig() {
    reportingMode = ConformanceReportingMode.RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    baseConfiguration =
        """
        library_level_non_allowlisted_conformance_violations_behavior: RECORD_ONLY
        requirement: {
          rule_id: "gws:goog.Promise.X"
          type: BANNED_NAME
          error_message: "Prefer using native Promise equivalents. See go/gws-js-conformance#goog-promise"

          value: "goog.Promise.all"
        }
        """;
    extendingConfiguration =
        """
        requirement: {
          extends: 'gws:goog.Promise.X'
        }
        """;

    // respects the library-level behavior in the base config and does not warn
    testNoWarning(
        """
        goog.Promise.all();
        """);
  }

  @Test
  public void testLibraryLevelConformance_requiresRuleIdOrExtends_failsWhenBothMissing() {
    reportingMode = ConformanceReportingMode.RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    configuration =
        """
        library_level_non_allowlisted_conformance_violations_behavior: RECORD_ONLY
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
        }
        """;

    testError(
        "eval();",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        "Invalid requirement. Reason: Library-level conformance requirements require their"
            + " rule_id or extends field set.\n"
            + "Requirement spec:\n"
            + "error_message: \"eval is not allowed\"\n"
            + "type: BANNED_NAME\n"
            + "value: \"eval\"\n");
  }

  @Test
  public void testLibraryLevelConformance_requiresRuleIdOrExtends_passesWhenRuleIdPresent() {
    reportingMode = ConformanceReportingMode.RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    configuration =
        """
        library_level_non_allowlisted_conformance_violations_behavior: RECORD_ONLY
        requirement: {
          rule_id: 'eval-rule'
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
        }
        """;

    testNoWarning("eval();");
  }

  @Test
  public void testLibraryLevelConformance_requiresRuleIdOrExtends_passesWhenExtendsPresent() {
    reportingMode = ConformanceReportingMode.RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    configuration = "";
    baseConfiguration =
        """
        requirement: {
          rule_id: 'base-rule'
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
        }
        """;
    extendingConfiguration =
        """
        library_level_non_allowlisted_conformance_violations_behavior: RECORD_ONLY
        requirement: {
          extends: 'base-rule'
        }
        """;

    testNoWarning("eval();");
  }

  @Test
  public void
      testLibraryLevelConformance_requiresRuleIdOrExtends_passesWhenBehaviorIsNotRecordOnly() {
    reportingMode = ConformanceReportingMode.RESPECT_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    configuration =
        """
        library_level_non_allowlisted_conformance_violations_behavior: REPORT_AS_BUILD_ERROR
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
        }
        """;

    testWarning("eval();", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testLibraryLevelConformance_requiresRuleIdOrExtends_passesWhenNotLibraryLevelMode() {
    reportingMode = ConformanceReportingMode.IGNORE_LIBRARY_LEVEL_BEHAVIOR_SPECIFIED_IN_CONFIG;
    allowSourcelessWarnings();
    configuration =
        """
        library_level_non_allowlisted_conformance_violations_behavior: RECORD_ONLY
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'eval is not allowed'
        }
        """;

    testWarning("eval();", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testCustomBanUnknownProp_mergeConfigWithValue() {
    configuration =
        config(
                rule("BanUnknownTypedClassPropsReferences"),
                "My message",
                "  rule_id: 'x'",
                "  allow_extending_value: true")
            + """
            requirement: {
              extends: 'x'
              value: 'F'
            }

            """;

    testNoWarning(
        """
        /** @typedef {?} */ var Unk;
        /** @constructor */ function F() { /** @type {?Unk} */ this.prop = null; };
        F.prototype.method = function() { alert(this.prop); }
        """);
  }

  @Test
  public void testCustomBanUnknownInterfaceProp1() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    String js =
        """
        /** @interface */ function I() {}
        I.prototype.method = function() {};
        I.prototype.gak;
        /** @param {!I} a */
        function f(a) {
          a.gak();
        }
        """;

    testWarning(
        js,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message\nThe property \"gak\" on type \"I\"");
  }

  @Test
  public void testCustomBanUnknownInterfaceProp2() {
    configuration =
        config(rule("BanUnknownTypedClassPropsReferences"), "My rule message", value("String"));

    testNoWarning(
        """
        /** @interface */ function I() {}
        I.prototype.method = function() {};
        /** @param {I} a */ function f(a) {
          a.method();
        }
        """);
  }

  @Test
  public void testCustomBanGlobalVars1() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanGlobalVars'
          error_message: 'BanGlobalVars Message'
        }
        """;

    testWarning(
        "var x;", CheckConformance.CONFORMANCE_VIOLATION, "Violation: BanGlobalVars Message");

    testWarning(
        "function fn() {}",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanGlobalVars Message");

    testNoWarning("goog.provide('x');");

    testNoWarning("/** @externs */ var x;");

    // TODO(johnlenz): This might be overly conservative but doing otherwise is more complicated
    // so let see if we can get away with this.
    testWarning(
        "goog.provide('x'); var x;",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanGlobalVars Message");
  }

  @Test
  public void testCustomBanGlobalVars2() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanGlobalVars'
          error_message: 'BanGlobalVars Message'
        }
        """;

    testNoWarning(
        """
        goog.scope(function() {
          var x = {y: 'y'}
          var z = {
             [x.y]: 2
          }
        });
        """);

    // Test with let and const
    testNoWarning(
        """
        goog.scope(function() {
          let x = {y: 'y'}
          let z = {
             [x.y]: 2
          }
        });
        """);

    testNoWarning(
        """
        goog.scope(function() {
          const x = {y: 'y'}
          const z = {
             [x.y]: 2
          }
        });
        """);
  }

  @Test
  public void testCustomBanGlobalVarsWithDestructuring() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanGlobalVars'
          error_message: 'BanGlobalVars Message'
        }
        """;

    testWarning(
        "var [x] = [];",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanGlobalVars Message");

    testNoWarning("/** @externs */ var [x] = [];");
  }

  @Test
  public void testCustomBanGlobalVarsWithAllowlist() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanGlobalVars'
          value: 'foo'
          value: 'bar'
          error_message: 'BanGlobalVars Message'
        }
        """;

    testWarning(
        "var baz;", CheckConformance.CONFORMANCE_VIOLATION, "Violation: BanGlobalVars Message");

    testNoWarning("var foo; var bar;");
  }

  @Test
  public void testBanGlobalVarsInEs6Module() {
    // ES6 modules cannot be type checked yet
    disableTypeCheck();
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanGlobalVars'
          error_message: 'BanGlobalVars Message'
        }
        """;

    testNoWarning("export function foo() {}");
    testNoWarning("var s; export {x}");
    testNoWarning("export var s;");
  }

  @Test
  public void testCustomBanUnresolvedType() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnresolvedType'
          error_message: 'BanUnresolvedType Message'
        }
        """;

    testWarning(
        "goog.forwardDeclare('Foo'); /** @param {Foo} a */ function f(a) {a.foo()};",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanUnresolvedType Message\nReference to type 'Foo' never resolved.");

    testWarning(
        "goog.forwardDeclare('Foo'); /** @type {Foo} */ var f = makeFoo(); f.foo();",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanUnresolvedType Message\nReference to type 'Foo' never resolved.");

    test(
        srcs(
            """
            goog.forwardDeclare('Foo');
            goog.forwardDeclare('Bar');
            /** @param {?Foo|Bar} foobar */
            function f(foobar) {
              return foobar.m();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: BanUnresolvedType Message
                Reference to type 'Foo|Bar' never resolved.
                """));

    testNoWarning(
        """
        /**
         *  @param {!Object<string, ?>} data
         */
        function foo(data) {
          data['bar'].baz();
        }
        """);
  }

  @Test
  public void testCustomStrictBanUnresolvedType() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$StrictBanUnresolvedType'
          error_message: 'StrictBanUnresolvedType Message'
        }
        """;

    testWarning(
        "goog.forwardDeclare('Foo'); /** @param {Foo} a */ var f = function(a) {}",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: StrictBanUnresolvedType Message\nReference to type 'Foo' never resolved.");

    testWarning(
        srcs("goog.forwardDeclare('Foo'); /** @param {!Foo} a */ var f;", "f(5);"),
        TypeValidator.TYPE_MISMATCH_WARNING);

    testWarning(
        srcs(
            "goog.forwardDeclare('Foo'); /** @return {!Foo} */ var f;", //
            "f();"),
        CheckConformance.CONFORMANCE_VIOLATION);

    test(
        srcs(
            """
            goog.forwardDeclare('Foo');
            goog.forwardDeclare('Bar');
            /**
             * @param {?Foo} foo
             * @param {?Bar} bar
             */
            function f(foo, bar) {
              return foo || bar;
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: StrictBanUnresolvedType Message
                Reference to type 'Foo' never resolved.
                """),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: StrictBanUnresolvedType Message
                Reference to type 'Bar' never resolved.
                """),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: StrictBanUnresolvedType Message
                Reference to type 'Foo' never resolved.
                """),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: StrictBanUnresolvedType Message
                Reference to type 'Bar|Foo' never resolved.
                """),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: StrictBanUnresolvedType Message
                Reference to type 'Bar' never resolved.
                """));
  }

  @Test
  public void testMergeRequirementsWhitelist() {
    Compiler compiler = createCompiler();
    ConformanceConfig.Builder builder = ConformanceConfig.newBuilder();
    builder
        .addRequirementBuilder()
        .setRuleId("a")
        .addWhitelist("x")
        .addWhitelistRegexp("m")
        .addWhitelistEntry(
            RequirementScopeEntry.newBuilder().addPrefix("x2").addRegexp("m2").build());
    builder
        .addRequirementBuilder()
        .setExtends("a")
        .addWhitelist("y")
        .addWhitelistRegexp("n")
        .addWhitelistEntry(
            RequirementScopeEntry.newBuilder().addPrefix("a2").addRegexp("y2").build());
    CheckConformance checkConformance = new CheckConformance(compiler);
    List<Requirement> requirements =
        checkConformance.mergeRequirements(
            compiler,
            ImmutableList.of(builder.build()),
            /* isLibraryLevelConformanceReportingMode= */ false);
    assertThat(requirements).hasSize(1);
    Requirement requirement = requirements.get(0);
    assertThat(requirement.getWhitelistCount()).isEqualTo(2);
    assertThat(requirement.getWhitelistRegexpCount()).isEqualTo(2);
    assertThat(requirement.getWhitelistEntryCount()).isEqualTo(2);
  }

  @Test
  public void testMergeRequirementsAllowlist() {
    Compiler compiler = createCompiler();
    ConformanceConfig.Builder builder = ConformanceConfig.newBuilder();
    builder
        .addRequirementBuilder()
        .setRuleId("a")
        .addAllowlist("x")
        .addAllowlistRegexp("m")
        .addAllowlistEntry(
            RequirementScopeEntry.newBuilder().addPrefix("x2").addRegexp("m2").build());
    builder
        .addRequirementBuilder()
        .setExtends("a")
        .addAllowlist("y")
        .addAllowlistRegexp("n")
        .addAllowlistEntry(
            RequirementScopeEntry.newBuilder().addPrefix("a2").addRegexp("y2").build());
    CheckConformance checkConformance = new CheckConformance(compiler);
    List<Requirement> requirements =
        checkConformance.mergeRequirements(
            compiler,
            ImmutableList.of(builder.build()),
            /* isLibraryLevelConformanceReportingMode= */ false);
    assertThat(requirements).hasSize(1);
    Requirement requirement = requirements.get(0);
    assertThat(requirement.getAllowlistCount()).isEqualTo(2);
    assertThat(requirement.getAllowlistRegexpCount()).isEqualTo(2);
    assertThat(requirement.getAllowlistEntryCount()).isEqualTo(2);
  }

  @Test
  public void testMergeRequirementsErrorMessage() {
    Compiler compiler = createCompiler();
    ConformanceConfig.Builder builder = ConformanceConfig.newBuilder();
    builder.addRequirementBuilder().setRuleId("a").setErrorMessage("Root message.");
    builder.addRequirementBuilder().setExtends("a").setErrorMessage("Project message.");
    CheckConformance checkConformance = new CheckConformance(compiler);
    List<Requirement> requirements =
        checkConformance.mergeRequirements(
            compiler,
            ImmutableList.of(builder.build()),
            /* isLibraryLevelConformanceReportingMode= */ false);
    assertThat(requirements).hasSize(1);
    assertThat(requirements.get(0).getErrorMessage()).isEqualTo("Root message. Project message.");
  }

  @Test
  public void testMergeRequirementsWhitelist_findsDuplicates() {
    Compiler compiler = createCompiler();
    ErrorManager errorManager = new BlackHoleErrorManager();
    compiler.setErrorManager(errorManager);
    ConformanceConfig.Builder builder = ConformanceConfig.newBuilder();
    builder.addRequirementBuilder().addWhitelist("x").addWhitelist("x");
    ConformanceConfig config = builder.build();
    CheckConformance checkConformance = new CheckConformance(compiler);
    List<Requirement> requirements =
        checkConformance.mergeRequirements(
            compiler,
            ImmutableList.of(config),
            /* isLibraryLevelConformanceReportingMode= */ false);
    assertThat(requirements.get(0).getWhitelistCount()).isEqualTo(1);
    assertThat(errorManager.getErrorCount()).isEqualTo(0);
  }

  @Test
  public void testMergeRequirementsAllowlist_findsDuplicates() {
    Compiler compiler = createCompiler();
    ErrorManager errorManager = new BlackHoleErrorManager();
    compiler.setErrorManager(errorManager);
    ConformanceConfig.Builder builder = ConformanceConfig.newBuilder();
    builder.addRequirementBuilder().addAllowlist("x").addAllowlist("x");
    ConformanceConfig config = builder.build();

    CheckConformance checkConformance = new CheckConformance(compiler);
    List<Requirement> requirements =
        checkConformance.mergeRequirements(
            compiler,
            ImmutableList.of(config),
            /* isLibraryLevelConformanceReportingMode= */ false);
    assertThat(requirements.get(0).getAllowlistCount()).isEqualTo(1);
    assertThat(errorManager.getErrorCount()).isEqualTo(0);
  }

  @Test
  public void testCustomBanNullDeref1() {
    configuration = config(rule("BanNullDeref"), "My rule message");

    String externs = EXTERNS + "String.prototype.prop;";

    testWarning(
        externs(externs),
        srcs("/** @param {string|null} n */ function f(n) { alert(n.prop); }"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message");

    testWarning(
        externs(externs),
        srcs("/** @param {string|null} n */ function f(n) { alert(n['prop']); }"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {string|null} n */
            function f(n) { alert('prop' in n); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message");

    testWarning(
        externs(externs),
        srcs("/** @param {string|undefined} n */ function f(n) { alert(n.prop); }"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message");

    testWarning(
        externs(externs),
        srcs("/** @param {?Function} fnOrNull */ function f(fnOrNull) { fnOrNull(); }"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message");

    testWarning(
        externs(externs),
        srcs("/** @param {?Function} fnOrNull */ function f(fnOrNull) { new fnOrNull(); }"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message");

    testNoWarning(
        externs(externs), srcs("/** @param {string} n */ function f(n) { alert(n.prop); }"));

    testNoWarning(externs(externs), srcs("/** @param {?} n */ function f(n) { alert(n.prop); }"));
  }

  @Test
  public void testCustomBanNullDeref2() {
    configuration = config(rule("BanNullDeref"), "My rule message");

    String externs = EXTERNS + "String.prototype.prop;";

    final String code = "/** @param {?String} n */ function f(n) { alert(n.prop); }";

    testWarning(
        externs(externs),
        srcs(code),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message");

    configuration = config(rule("BanNullDeref"), "My rule message", value("String"));

    testNoWarning(externs(externs), srcs(code));
  }

  @Test
  public void testCustomBanNullDeref3() {
    configuration = config(rule("BanNullDeref"), "My rule message");

    final String typedefExterns =
        EXTERNS
            + """
            /** @fileoverview */
            /** @const */ var ns = {};
            /** @enum {number} */ ns.Type.State = {OPEN: 0};
            /** @typedef {{a:string}} */ ns.Type;
            """;

    final String code =
        """
        /** @return {void} n */
        function f() { alert(ns.Type.State.OPEN); }
        """;
    testNoWarning(externs(typedefExterns), srcs(code));
  }

  @Test
  public void testCustomBanNullDeref4() {
    configuration = config(rule("BanNullDeref"), "My rule message");

    testNoWarning(
        """
        /** @param {*} x */
        function f(x) {
          return x.toString();
        }
        """);
  }

  @Test
  public void testRequireUseStrict0() {
    configuration = config(rule("RequireUseStrict"), "My rule message");

    testWarning("anything;", CheckConformance.CONFORMANCE_VIOLATION, "Violation: My rule message");
  }

  @Test
  public void testRequireUseStrictScript() {
    configuration = config(rule("RequireUseStrict"), "My rule message");

    testNoWarning("'use strict';");
  }

  @Test
  public void testRequireUseStrictGoogModule() {
    configuration = config(rule("RequireUseStrict"), "My rule message");

    testNoWarning("goog.module('foo');");
  }

  @Test
  public void testRequireUseStrictEs6Module() {
    configuration = config(rule("RequireUseStrict"), "My rule message");
    enableRewriteEsModules();

    testNoWarning("export var x = 2;");
  }

  @Test
  public void testBanCreateElement() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateElement'
          error_message: 'BanCreateElement Message'
          value: 'script'
        }
        """;

    testWarning(
        "goog.dom.createElement('script');",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testWarning(
        "goog.dom.createDom('script', {});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @constructor */ function Document() {}
            /** @const {!Document} */ var document;
            /** @const */ goog.dom = {};
            /** @constructor */ goog.dom.DomHelper = function() {};
            """;

    testWarning(
        externs(externs),
        srcs("document.createElement('script');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testWarning(
        externs(externs),
        srcs("new goog.dom.DomHelper().createElement('script');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testWarning(
        externs(externs),
        srcs("function f(/** ?Document */ doc) { doc.createElement('script'); }"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testNoWarning("goog.dom.createElement('iframe');");
    testNoWarning("goog.dom.createElement(goog.dom.TagName.SCRIPT);");
  }

  @Test
  public void testBanCreateDom() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateDom'
          error_message: 'BanCreateDom Message'
          value: 'iframe.src'
          value: 'div.class'
        }
        """;

    testWarning(
        "goog.dom.createDom('iframe', {'src': src});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom('iframe', {'src': src, 'name': ''}, '');",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom(goog.dom.TagName.IFRAME, {'src': src});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom('div', 'red');",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom('div', ['red']);",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom('DIV', ['red']);",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @const */ goog.dom = {};
            /** @constructor */ goog.dom.DomHelper = function() {};
            """;

    testWarning(
        externs(externs),
        srcs("new goog.dom.DomHelper().createDom('iframe', {'src': src});"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom(tag, {'src': src});",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION,
        "Possible violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom('iframe', attrs);",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION,
        "Possible violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom(tag, attrs);",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION,
        "Possible violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom('iframe', x ? {'src': src} : 'class');",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION,
        "Possible violation: BanCreateDom Message");

    // Give a possible violation message if there are computed properties.
    testWarning(
        "goog.dom.createDom('iframe', {['not_src']: src});",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION,
        """
        Possible violation: BanCreateDom Message
        The type information available for this expression is too loose to ensure conformance.
        """);

    testNoWarning("goog.dom.createDom('iframe');");
    testNoWarning("goog.dom.createDom('iframe', {'src': ''});");
    testNoWarning("goog.dom.createDom('iframe', {'name': name});");
    testNoWarning("goog.dom.createDom('iframe', 'red' + '');");
    testNoWarning("goog.dom.createDom('iframe', ['red']);");
    testNoWarning("goog.dom.createDom('iframe', undefined);");
    testNoWarning("goog.dom.createDom('iframe', null);");
    testNoWarning("goog.dom.createDom('img', {'src': src});");
    testNoWarning("goog.dom.createDom('img', attrs);");
    testNoWarning(
        """
        goog.dom.createDom(
        'iframe', /** @type {?string|!Array|undefined} */ (className));
        """);
    testNoWarning("goog.dom.createDom(tag, {});");
    testNoWarning(
        """
        /** @enum {string} */ var Classes = {A: ''};
        goog.dom.createDom('iframe', Classes.A);
        """);
  }

  @Test
  public void testBanCreateDomIgnoreLooseType() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateDom'
          error_message: 'BanCreateDom Message'
          report_loose_type_violations: false
          value: 'iframe.src'
        }
        """;

    testWarning(
        "goog.dom.createDom('iframe', {'src': src});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testNoWarning("goog.dom.createDom('iframe', attrs);");
    testNoWarning("goog.dom.createDom(tag, {'src': src});");
  }

  @Test
  public void testBanCreateDomTagNameType() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateDom'
          error_message: 'BanCreateDom Message'
          value: 'div.class'
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @const */ goog.dom = {};
            /** @constructor @template T */ goog.dom.TagName = function() {};
            /** @type {!goog.dom.TagName<!HTMLDivElement>} */
            goog.dom.TagName.DIV = new goog.dom.TagName();
            /** @constructor */ function HTMLDivElement() {}

            """;

    testWarning(
        externs(externs),
        srcs(
            """
            function f(/** !goog.dom.TagName<!HTMLDivElement> */ div) {
              goog.dom.createDom(div, 'red');
            }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        externs(externs),
        srcs(
            """
            const TagName = goog.dom.TagName;
            goog.dom.createDom(TagName.DIV, 'red');
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");
  }

  @Test
  public void testBanCreateDomMultiType() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateDom'
          error_message: 'BanCreateDom Message'
          value: 'h2.class'
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @const */ goog.dom = {};
            /** @constructor @template T */ goog.dom.TagName = function() {}
            /** @constructor */ function HTMLHeadingElement() {}

            """;

    testWarning(
        externs(externs),
        srcs(
            """
            function f(/** !goog.dom.TagName<!HTMLHeadingElement> */ heading) {
              goog.dom.createDom(heading, 'red');
            }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");
  }

  @Test
  public void testBanCreateDomAnyTagName() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateDom'
          error_message: 'BanCreateDom Message'
          value: '*.innerHTML'
        }
        """;

    testWarning(
        "goog.dom.createDom('span', {'innerHTML': html});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom(tag, {'innerHTML': html});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom('span', attrs);",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION,
        "Possible violation: BanCreateDom Message");

    testNoWarning("goog.dom.createDom('span', {'innerHTML': ''});");
    testNoWarning("goog.dom.createDom('span', {'innerhtml': html});");
  }

  @Test
  public void testBanCreateDomTextContent() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateDom'
          error_message: 'BanCreateDom Message'
          value: 'script.textContent'
        }
        """;

    testWarning(
        "goog.dom.createDom('script', {}, source);",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom('script', {'textContent': source});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom(script, {}, source);",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION,
        "Possible violation: BanCreateDom Message");

    testNoWarning("goog.dom.createDom('script', {});");
    testNoWarning("goog.dom.createDom('span', {'textContent': text});");
    testNoWarning("goog.dom.createDom('span', {}, text);");
  }

  @Test
  public void testBanElementSetAttribute() {
    configuration =
        """
        requirement: {

          type: CUSTOM

          value: 'src'

          value: 'HREF'

          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanElementSetAttribute'

          report_loose_type_violations: false

          error_message: 'BanSetAttribute Message'

        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @constructor */ function Element() {}
            /** @constructor @extends {Element} */ function HTMLScriptElement() {}

            """;

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttribute('SRc', 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttribute('href', 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttributeNS(null, 'SRc', 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement)['SRc'] = 'xxx';"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement)['href'] = 'xxx';"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testNoWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttributeNS('ns', 'data-random', 'xxx')"));

    testNoWarning(
        externs(externs), srcs("(new HTMLScriptElement).setAttribute('data-random', 'xxx')"));

    testNoWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttributeNS(null, 'data-random', 'xxx')"));

    testNoWarning(externs(externs), srcs("(new HTMLScriptElement)['innerHTML'] = 'xxx';"));

    testNoWarning(
        externs(externs), srcs("var attr = 'unknown'; (new HTMLScriptElement)[attr] =  'xxx';"));

    testNoWarning(
        externs(externs),
        srcs("var attr = 'unknown'; (new HTMLScriptElement).setAttributeNS(null, attr, 'xxx')"));

    testNoWarning(
        externs(externs),
        srcs(
            """
            /** @param {string|null} attr */
            function foo(attr) { (new HTMLScriptElement)[attr] =  'xxx'; }
            """));

    testNoWarning(
        externs(externs),
        srcs(
            """
            const foo = 'safe';
            var bar = foo;
            (new HTMLScriptElement).setAttribute(bar, 'xxx');
            """));

    testNoWarning(externs(externs), srcs("(new HTMLScriptElement)['data-random'] = 'xxx';"));

    testNoWarning(
        externs(externs),
        srcs(
            """
            const foo = 'safe';
            const bar = foo;
            (new HTMLScriptElement).setAttribute(bar, 'xxx');
            """));
  }

  @Test
  public void testBanElementSetAttributeLoose() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          value: 'src'
          value: 'HREF'
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanElementSetAttribute'
          error_message: 'BanSetAttribute Message'
          report_loose_type_violations: true
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @constructor */ function Element() {}
            /** @constructor @extends {Element} */ function HTMLScriptElement() {}
            """;

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttribute('SRc', 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttribute('href', 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttributeNS(null, 'SRc', 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttributeNS('ns', 'data-random', 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("var attr = 'unknown'; (new HTMLScriptElement).setAttributeNS(null, attr, 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testNoWarning(
        externs(externs), srcs("(new HTMLScriptElement).setAttribute('data-random', 'xxx')"));

    testNoWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).setAttributeNS(null, 'data-random', 'xxx')"));

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement)['SRc'] = 'xxx';"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement)['src'] = 'xxx';"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement)['href'] = 'xxx';"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement)['innerHTML'] = 'xxx';"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testNoWarning(
        externs(externs), srcs("const attr = 'unknown'; (new HTMLScriptElement)[attr] =  'xxx';"));

    testWarning(
        externs(externs),
        srcs("var attr = 'unknown'; (new HTMLScriptElement)[attr] =  'xxx';"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {string|null} attr */
            function foo(attr) { (new HTMLScriptElement)[attr] =  'xxx'; }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs(
            """
            const foo = 'safe';
            var bar = foo;
            (new HTMLScriptElement).setAttribute(bar, 'xxx');
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testNoWarning(externs(externs), srcs("(new HTMLScriptElement)['data-random'] = 'xxx';"));

    testNoWarning(
        externs(externs),
        srcs(
            """
            const foo = 'safe';
            const bar = foo;
            (new HTMLScriptElement).setAttribute(bar, 'xxx');
            """));

    testNoWarning(
        externs(externs),
        srcs(
            """
            /** @const */
            var foo = 'safe';
            (new HTMLScriptElement).setAttribute(foo, 'xxx');
            """));

    testNoWarning(
        externs(externs),
        srcs(
            """
            goog.provide('test.Attribute');
            /** @const */
            test.Attribute.foo = 'safe';
            (new HTMLScriptElement).setAttribute(test.Attribute.foo, 'xxx');
            """));

    testNoWarning(
        externs(externs),
        srcs(
            """
            goog.provide('test.Attribute');

            /** @enum {string} */
            test.Attribute = {SRC: 'src', HREF: 'href', SAFE: 'safe'};
            """,
            """
            goog.module('test.setAttribute');

            const Attribute = goog.require('test.Attribute');

            const attr = Attribute.SAFE;
            (new HTMLScriptElement).setAttribute(attr, 'xxx');
            """));

    testNoWarning(
        externs(externs),
        srcs(
            """
            goog.provide('xid');
            goog.provide('xid.String');
            /** @enum {string} */ xid.String = {DO_NOT_USE: ''};
            /**
             * @param {string} id
             * @return {xid.String}
             */
            xid = function(id) {return /** @type {xid.String} */ (id);};
            const attr = xid('src');
            (new HTMLScriptElement).setAttribute(attr, 'xxx');
            (new HTMLScriptElement)[attr] = 'xxx';
            """));
  }

  @Test
  public void testBanSettingAttributes() {
    configuration =
        """
        requirement: {

          type: CUSTOM

          value: 'Element.prototype.attr'

          value: 'Foo.prototype.attrib'

          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanSettingAttributes'

          error_message: 'BanSettingAttributes Message'

        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @constructor */ function Foo() {}
            /** @constructor */ function Bar() {}
            /** @constructor */ function Element() {}
            /** @constructor @extends {Element} */ function HTMLScriptElement() {}
            """;

    testWarning(
        externs(externs),
        srcs("(new Foo).attrib('SRc', 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    testWarning(
        externs(externs),
        srcs("(new HTMLScriptElement).attr('href', 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    testNoWarning(externs(externs), srcs("(new Bar).attr('src', 'xxx')"));

    testNoWarning(externs(externs), srcs("(new Foo).attrib('src')"));

    testNoWarning(externs(externs), srcs("(new HTMLScriptElement).attrib('src', 'xxx')"));

    testNoWarning(externs(externs), srcs("(new HTMLScriptElement).attr('data-random', 'xxx')"));

    testWarning(
        externs(externs),
        srcs(
            """
            const foo = 'safe';
            var bar = foo;
            (new HTMLScriptElement).attr(bar, 'xxx');
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    testNoWarning(
        externs(externs),
        srcs(
            """
            const foo = 'safe';
            const bar = foo;
            (new HTMLScriptElement).attr(bar, 'xxx');
            """));

    testNoWarning(
        externs(externs),
        srcs(
            """
            goog.provide('test.Attribute');

            /** @enum {string} */
            test.Attribute = {SRC: 'src', HREF: 'href', SAFE: 'safe'};
            """,
            """
            goog.module('test.attr');

            const Attribute = goog.require('test.Attribute');

            const attr = Attribute.SAFE;
            (new HTMLScriptElement).attr(attr, 'xxx');
            """));

    testNoWarning(
        externs(externs),
        srcs(
            """
            goog.provide('xid');
            goog.provide('xid.String');
            /** @enum {string} */ xid.String = {DO_NOT_USE: ''};
            /**
             * @param {string} id
             * @return {xid.String}
             */
            xid = function(id) {return /** @type {xid.String} */ (id);};
            const attr = xid('src');
            (new HTMLScriptElement).attr(attr, 'xxx');
            """));
  }

  @Test
  public void testBanExecCommand() {
    configuration =
        """
        requirement: {

          type: CUSTOM

          value: 'insertHTML'

          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanExecCommand'

          error_message: 'BanExecCommand message'

        }
        """;

    String externs = DEFAULT_EXTERNS + "/** @constructor */ function Document() {}";

    testWarning(
        externs(externs),
        srcs("(new Document).execCommand('insertHtml', false, 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanExecCommand message");

    testNoWarning(externs(externs), srcs("(new Document).execCommand('bold')"));
  }

  @Test
  public void testBannedProperty_optionalChain() {
    String externs =
        DEFAULT_EXTERNS
            + """
            /** @constructor */ function C() {}
            /** @type {string} */
            C.prototype.p;
            /** @return {string} */
            C.prototype.m = function() { return ''; };
            /** @constructor */ function D() {}
            /** @type {string} */
            D.prototype.p;
            function use(a) {};
            """;

    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'C.prototype.p'
          error_message: 'Use of C.p is not allowed'
        }
        """;

    testWarning(
        externs(externs),
        srcs("use(new C()?.p);"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: Use of C.p is not allowed");

    testWarning(
        externs(externs),
        srcs("use(new C()?.['p']);"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: Use of C.p is not allowed");

    testNoWarning(externs(externs), srcs("use(new D()?.p);"));
    // Receivers narrowed to null or undefined short-circuit and must not trigger loose-type
    // warnings.
    testNoWarning(externs(externs), srcs("const x = null; use(x?.p);"));
    testNoWarning(externs(externs), srcs("use(undefined?.p);"));
    testNoWarning(externs(externs), srcs("use(undefined?.['p']);"));
    testNoWarning(
        externs(externs), srcs("/** @param {null|undefined} x */ function f(x) { use(x?.p); }"));
    // Non-optional-chain null receivers and unresolved forward-declared receivers still report
    // loose-type violations.
    test(
        externs(externs),
        srcs("const x = null; use(x.p);"),
        warning(TypeValidator.TYPE_MISMATCH_WARNING),
        warning(CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION));
    testWarning(
        externs(externs),
        srcs("goog.forwardDeclare('Foo'); /** @param {!Foo} x */ function f(x) { use(x?.p); }"),
        warning(CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION));
    testWarning(
        externs(externs),
        srcs("goog.forwardDeclare('Foo'); /** @param {?Foo} x */ function f(x) { use(x?.p); }"),
        warning(CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION));

    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY_READ
          value: 'C.prototype.p'
          error_message: 'Use of C.p is not allowed'
        }
        """;

    testWarning(
        externs(externs),
        srcs("use(new C()?.p);"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: Use of C.p is not allowed");

    testNoWarning(externs(externs), srcs("use(new D()?.p);"));
    testNoWarning(externs(externs), srcs("const x = null; use(x?.p);"));
    testNoWarning(externs(externs), srcs("use(undefined?.p);"));

    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY_CALL
          value: 'C.prototype.m'
          error_message: 'Use of C.m is not allowed'
        }
        """;

    testWarning(
        externs(externs),
        srcs("new C()?.m();"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: Use of C.m is not allowed");

    testWarning(
        externs(externs),
        srcs("new C().m?.();"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: Use of C.m is not allowed");

    testNoWarning(externs(externs), srcs("use(new C()?.m);"));
    testNoWarning(externs(externs), srcs("const x = null; x?.m();"));
    testNoWarning(externs(externs), srcs("undefined?.m();"));
  }

  @Test
  public void testBannedName_optionalChain() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'foo.bar.baz'
          error_message: 'foo.bar.baz is not allowed'
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @const */ var foo = {};
            /** @const */ foo.bar = {};
            foo.bar.baz = function() {};
            foo.bar.qux = function() {};
            function getFoo() { return foo; }
            """;

    testWarning(
        externs(externs),
        srcs("foo?.bar.baz();"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: foo.bar.baz is not allowed");

    testWarning(
        externs(externs),
        srcs("foo.bar?.baz();"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: foo.bar.baz is not allowed");

    testWarning(
        externs(externs),
        srcs("(foo?.bar).baz();"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: foo.bar.baz is not allowed");

    testNoWarning(externs(externs), srcs("foo?.bar.qux();"));
    testNoWarning(externs(externs), srcs("(foo?.bar).qux();"));
    testNoWarning(externs(externs), srcs("getFoo()?.bar.baz();"));
    testNoWarning(externs(externs), srcs("function f(foo) { foo?.bar.baz(); }"));

    configuration =
        """
        requirement: {
          type: BANNED_NAME_CALL
          value: 'Function'
          error_message: 'Calling Function is not allowed.'
        }
        """;

    testNoWarning("f instanceof Function");
    testWarning("Function?.(str);", CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void testRestrictedCall_optionalChain() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_METHOD_CALL
          value: 'C.prototype.m:function(number)'
          error_message: 'm method param must be number'
        }
        """;

    String code =
        """
        /** @constructor */ function C() {}
        /** @param {*} a */
        C.prototype.m = function(a){}
        """;

    testNoWarning(code + "new C()?.m(1);");
    testWarning(code + "new C()?.m('str');", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "new C().m?.('str');", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "new C()?.m.call(new C(), 'str');", CheckConformance.CONFORMANCE_VIOLATION);

    // A receiver narrowed to null or undefined restricts to NO_TYPE, which is a subtype of every
    // type. These calls never run, so they aren't violations.
    testNoWarning(code + "const x = null; x?.m('str');");
    testNoWarning(code + "undefined?.m('str');");

    configuration =
        """
        requirement: {
          type: RESTRICTED_NAME_CALL
          value: 'ns.f:function(number)'
          error_message: 'f param must be number'
        }
        """;

    code =
        """
        /** @const */ var ns = {};
        /** @param {*} a */
        ns.f = function(a) {};
        """;

    testNoWarning(code + "ns?.f(1);");
    testWarning(code + "ns?.f('str');", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "ns.f?.('str');", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "ns?.f.call(null, 'str');", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "ns?.f?.call(null, 'str');", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "(ns?.f).call(null, 'str');", CheckConformance.CONFORMANCE_VIOLATION);
    testNoWarning(code + "(ns?.f).call(null, 1);");
    testNoWarning(code + "function getObj() { return {a: {f: ns.f}}; } getObj().a.f('str');");
  }

  @Test
  public void testRestrictedMethodCall_bracketAccess() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_METHOD_CALL
          value: 'C.prototype.m:function(number)'
          error_message: 'm method param must be number'
        }
        """;

    String code =
        """
        /** @constructor */ function C() {}
        /** @param {*} a */
        C.prototype.m = function(a){}
        """;

    testNoWarning(code + "new C()['m'](1);");
    testWarning(code + "new C()['m']('str');", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "new C()?.['m']('str');", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(code + "new C()['m']?.('str');", CheckConformance.CONFORMANCE_VIOLATION);

    testNoWarning(code + "new C()['m'].call(new C(), 1);");
    testWarning(
        code + "new C()['m'].call(new C(), 'str');", CheckConformance.CONFORMANCE_VIOLATION);
    testWarning(
        code + "new C().m['call'](new C(), 'str');", CheckConformance.CONFORMANCE_VIOLATION);

    // The name of a dynamic key isn't known.
    testNoWarning(code + "const k = 'm'; new C()[k]('str');");
    testNoWarning(code + "const k = 'm'; new C()[k].call(new C(), 'str');");

    testNoWarning(code + "const x = null; x?.['m']('str');");
    testNoWarning(code + "undefined?.['m']('str');");
  }

  @Test
  public void testRestrictedPropertyWrite_bracketAccess() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_PROPERTY_WRITE
          value: 'Base.prototype.x:number'
          error_message: 'Only assign number'
        }
        """;

    String code =
        """
        /** @constructor */
        function Base() {}; Base.prototype.x;
        var b = new Base();
        """;

    testWarning(code + "b['x'] = 'a'", CheckConformance.CONFORMANCE_VIOLATION);
    testNoWarning(code + "b['x'] = 1");
    testNoWarning(code + "b['y'] = 'a'");
    testNoWarning(code + "const k = 'x'; b[k] = 'a'");
    testNoWarning(code + "var a = {}; a['x'] = 'a'");
    testWarning(
        code + "/** @type {?} */ var a = {}; a['x'] = 'a'",
        CheckConformance.CONFORMANCE_POSSIBLE_VIOLATION);
  }

  @Test
  public void testRestrictedPropertyWrite_undefinedType() {
    configuration =
        """
        requirement: {
          type: RESTRICTED_PROPERTY_WRITE
          value: 'Missing.prototype.x:number'
          error_message: 'Only assign number'
        }
        """;

    testNoWarning("var a = {}; a.x = 'a'");
    testNoWarning("var a = {}; a['x'] = 'a'");
  }

  @Test
  public void testBanCreateElement_optionalChain() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateElement'
          error_message: 'BanCreateElement Message'
          value: 'script'
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @constructor */ function Document() {}
            /** @const {!Document} */ var document;
            """;

    testWarning(
        externs(externs),
        srcs("document?.createElement('script');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testWarning(
        externs(externs),
        srcs("document.createElement?.('script');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testNoWarning(externs(externs), srcs("document?.createElement('div');"));

    testWarning(
        "goog?.dom.createElement('script');",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testWarning(
        "goog?.dom.createDom('script', {});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testNoWarning("goog?.dom.createElement('div');");
  }

  @Test
  public void testBanCreateElement_bracketAccess() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateElement'
          error_message: 'BanCreateElement Message'
          value: 'script'
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @constructor */ function Document() {}
            /** @const {!Document} */ var document;
            """;

    testWarning(
        externs(externs),
        srcs("document['createElement']('script');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testWarning(
        externs(externs),
        srcs("document?.['createElement']('script');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testNoWarning(externs(externs), srcs("document['createElement']('div');"));
    testNoWarning(externs(externs), srcs("const k = 'createElement'; document[k]('script');"));
    testNoWarning(externs(externs), srcs("const x = null; x?.['createElement']('script');"));

    testWarning(
        "goog.dom['createElement']('script');",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");

    testWarning(
        "goog.dom['createDom']('script', {});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateElement Message");
  }

  @Test
  public void testBanCreateDom_optionalChain() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateDom'
          error_message: 'BanCreateDom Message'
          value: 'iframe.src'
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @const */ goog.dom = {};
            /** @constructor */ goog.dom.DomHelper = function() {};
            """;

    testWarning(
        externs(externs),
        srcs("goog.dom.createDom?.('iframe', {'src': src});"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?goog.dom.DomHelper} helper */
            function f(helper) { helper?.createDom('iframe', {'src': src}); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?goog.dom.DomHelper} helper */
            function f(helper) { helper.createDom?.('iframe', {'src': src}); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?{helper: !goog.dom.DomHelper}} ctx */
            function f(ctx) { (ctx?.helper).createDom('iframe', {'src': src}); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testNoWarning(externs(externs), srcs("const x = null; x?.createDom('iframe', {'src': src});"));

    // Only a type mismatch warning (no conformance violation) when the optional-chain receiver
    // strips to empty.
    testWarning(
        externs(externs),
        srcs("const ctx = null; (ctx?.helper).createDom('iframe', {'src': src});"),
        warning(TypeValidator.TYPE_MISMATCH_WARNING));

    testNoWarning(
        externs(externs),
        srcs(
            """
            /** @param {?goog.dom.DomHelper} helper */
            function f(helper) { helper?.createDom('iframe', {'class': src}); }
            """));

    // Null stripping only applies to ?. calls or ?. receivers; plain calls on a nullable helper are
    // unchanged.
    testNoWarning(
        externs(externs),
        srcs(
            """
            /** @param {?goog.dom.DomHelper} helper */
            function f(helper) { helper.createDom(goog.dom.TagName.IFRAME, attrs); }
            """));

    testWarning(
        "goog?.dom.createDom('iframe', {'src': src});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        "goog.dom.createDom(goog?.dom.TagName.IFRAME, {'src': src});",
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testNoWarning("goog?.dom.createDom('iframe', {'src': ''});");
  }

  @Test
  public void testBanCreateDom_bracketAccess() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanCreateDom'
          error_message: 'BanCreateDom Message'
          value: 'iframe.src'
        }
        """;

    String externs =
        DEFAULT_EXTERNS
            + """
            /** @const */ goog.dom = {};
            /** @constructor */ goog.dom.DomHelper = function() {};
            """;

    testWarning(
        externs(externs),
        srcs("goog.dom['createDom']('iframe', {'src': src});"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {!goog.dom.DomHelper} helper */
            function f(helper) { helper['createDom']('iframe', {'src': src}); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?goog.dom.DomHelper} helper */
            function f(helper) { helper?.['createDom']('iframe', {'src': src}); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?goog.dom.DomHelper} helper */
            function f(helper) { (helper?.['createDom'])('iframe', {'src': src}); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanCreateDom Message");

    testNoWarning(
        externs(externs),
        srcs(
            """
            /** @param {!goog.dom.DomHelper} helper */
            function f(helper) { helper['createDom']('iframe', {'src': ''}); }
            """));

    testNoWarning(
        externs(externs),
        srcs(
            """
            /** @param {!goog.dom.DomHelper} helper */
            function f(helper) { const k = 'createDom'; helper[k]('iframe', {'src': src}); }
            """));

    // Plain calls on a nullable helper are unchanged.
    testNoWarning(
        externs(externs),
        srcs(
            """
            /** @param {?goog.dom.DomHelper} helper */
            function f(helper) { helper['createDom'](goog.dom.TagName.IFRAME, attrs); }
            """));

    testNoWarning(
        externs(externs), srcs("const x = null; x?.['createDom']('iframe', {'src': src});"));
  }

  @Test
  public void testBanElementSetAttribute_optionalChain() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          value: 'src'
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanElementSetAttribute'
          report_loose_type_violations: false
          error_message: 'BanSetAttribute Message'
        }
        """;

    String externs = DEFAULT_EXTERNS + "/** @constructor */ function Element() {}";

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Element} e */
            function f(e) { e?.setAttribute('src', 'xxx'); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new Element).setAttribute?.('src', 'xxx');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testNoWarning(externs(externs), srcs("(new Element)?.setAttribute('id', 'xxx');"));
    testNoWarning(externs(externs), srcs("const x = null; x?.setAttribute('src', 'xxx');"));
    testNoWarning(externs(externs), srcs("undefined?.setAttribute('src', 'xxx');"));
  }

  @Test
  public void testBanElementSetAttribute_bracketAccess() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          value: 'src'
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanElementSetAttribute'
          report_loose_type_violations: false
          error_message: 'BanSetAttribute Message'
        }
        """;

    String externs = DEFAULT_EXTERNS + "/** @constructor */ function Element() {}";

    testWarning(
        externs(externs),
        srcs("(new Element)['setAttribute']('src', 'xxx');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs("(new Element)['setAttributeNS'](null, 'src', 'xxx');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Element} e */
            function f(e) { e?.['setAttribute']('src', 'xxx'); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSetAttribute Message");

    testNoWarning(externs(externs), srcs("(new Element)['setAttribute']('id', 'xxx');"));
    testNoWarning(
        externs(externs), srcs("const k = 'setAttribute'; (new Element)[k]('src', 'xxx');"));
    testNoWarning(externs(externs), srcs("const x = null; x?.['setAttribute']('src', 'xxx');"));
    testNoWarning(externs(externs), srcs("undefined?.['setAttribute']('src', 'xxx');"));
  }

  @Test
  public void testBanSettingAttributes_optionalChain() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          value: 'Element.prototype.attr'
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanSettingAttributes'
          error_message: 'BanSettingAttributes Message'
        }
        """;

    String externs = DEFAULT_EXTERNS + "/** @constructor */ function Element() {}";

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Element} e */
            function f(e) { e?.attr('src', 'xxx'); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Element} e */
            function f(e) { e.attr?.('src', 'xxx'); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?{el: !Element}} ctx */
            function f(ctx) { (ctx?.el).attr('src', 'xxx'); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    // Null stripping only applies to ?. calls or ?. receivers; plain calls on a nullable Element
    // are unchanged.
    testNoWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Element} e */
            function f(e) { e.attr('src', 'xxx'); }
            """));

    // Only a type mismatch warning (no conformance violation) when the optional-chain receiver
    // strips to empty.
    testWarning(
        externs(externs),
        srcs("const ctx = null; (ctx?.el).attr('src', 'xxx');"),
        warning(TypeValidator.TYPE_MISMATCH_WARNING));

    testWarning(
        externs(externs),
        srcs("(new Element).attr?.('src', 'xxx');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    testNoWarning(externs(externs), srcs("(new Element)?.attr('id', 'xxx');"));
    testNoWarning(externs(externs), srcs("const x = null; x?.attr('src', 'xxx');"));
    testNoWarning(externs(externs), srcs("undefined?.attr('src', 'xxx');"));
  }

  @Test
  public void testBanSettingAttributes_bracketAccess() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          value: 'Element.prototype.attr'
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanSettingAttributes'
          error_message: 'BanSettingAttributes Message'
        }
        """;

    String externs = DEFAULT_EXTERNS + "/** @constructor */ function Element() {}";

    testWarning(
        externs(externs),
        srcs("(new Element)['attr']('src', 'xxx');"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Element} e */
            function f(e) { e?.['attr']('src', 'xxx'); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Element} e */
            function f(e) { (e?.['attr'])('src', 'xxx'); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanSettingAttributes Message");

    // Plain calls on a nullable Element are unchanged.
    testNoWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Element} e */
            function f(e) { e['attr']('src', 'xxx'); }
            """));

    testNoWarning(externs(externs), srcs("(new Element)['attr']('id', 'xxx');"));
    testNoWarning(externs(externs), srcs("const k = 'attr'; (new Element)[k]('src', 'xxx');"));
    testNoWarning(externs(externs), srcs("const x = null; x?.['attr']('src', 'xxx');"));
    testNoWarning(externs(externs), srcs("undefined?.['attr']('src', 'xxx');"));
  }

  @Test
  public void testBanExecCommand_optionalChain() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          value: 'insertHTML'
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanExecCommand'
          error_message: 'BanExecCommand message'
        }
        """;

    String externs = DEFAULT_EXTERNS + "/** @constructor */ function Document() {}";

    testWarning(
        externs(externs),
        srcs("(new Document)?.execCommand('insertHtml', false, 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanExecCommand message");

    testWarning(
        externs(externs),
        srcs("(new Document).execCommand?.('insertHtml', false, 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanExecCommand message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Document} doc */
            function f(doc) { doc?.execCommand('insertHtml', false, 'xxx'); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanExecCommand message");

    testNoWarning(externs(externs), srcs("(new Document)?.execCommand('bold')"));
    testNoWarning(
        externs(externs), srcs("const x = null; x?.execCommand('insertHtml', false, 'xxx')"));
    testNoWarning(externs(externs), srcs("undefined?.execCommand('insertHtml', false, 'xxx')"));
  }

  @Test
  public void testBanExecCommand_bracketAccess() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          value: 'insertHTML'
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanExecCommand'
          error_message: 'BanExecCommand message'
        }
        """;

    String externs = DEFAULT_EXTERNS + "/** @constructor */ function Document() {}";

    testWarning(
        externs(externs),
        srcs("(new Document)['execCommand']('insertHtml', false, 'xxx')"),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanExecCommand message");

    testWarning(
        externs(externs),
        srcs(
            """
            /** @param {?Document} doc */
            function f(doc) { doc?.['execCommand']('insertHtml', false, 'xxx'); }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanExecCommand message");

    testNoWarning(externs(externs), srcs("(new Document)['execCommand']('bold')"));
    testNoWarning(
        externs(externs),
        srcs("const k = 'execCommand'; (new Document)[k]('insertHtml', false, 'xxx')"));
    testNoWarning(
        externs(externs), srcs("const x = null; x?.['execCommand']('insertHtml', false, 'xxx')"));
    testNoWarning(externs(externs), srcs("undefined?.['execCommand']('insertHtml', false, 'xxx')"));
  }

  @Test
  public void testBanStaticThis() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanStaticThis'
          error_message: 'BanStaticThis Message'
        }
        """;

    testWarning(
        """
        class Foo {
          static bar() {
            this;
          }
        }
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanStaticThis Message");
    testWarning(
        """
        class Foo {
          static bar() {
            this.buzz();
          }
          static buzz() {}
        }
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanStaticThis Message");
    testWarning(
        """
        class Foo {
          static bar() {
            let fn = () => this;
          }
        }
        """,
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: BanStaticThis Message");

    testNoWarning("let fn = function() { this.buzz(); };");
    testNoWarning(
        """
        class Foo {
          bar() {
            this.buzz();
          }
          buzz() {}
        }
        """);
    testNoWarning(
        """
        class Foo {
          static buzz() {}
        }
        Foo.bar = function() {
          this.buzz();
        }
        """);
    testNoWarning(
        """
        class Foo {
          static bar() {
            let fn = function() { this; };
          }
        }
        """);
  }

  @Test
  public void testBanUnquotedObjectLiteralKeys() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnquotedObjectLiteralKeys'
          value: 'URLSearchParams'
          value: 'fetchHeaders:1'
          value: 'ns.createParams'
          error_message: 'Quote keys in object literals passed to URLSearchParams.'
        }
        """;

    Externs externs =
        externs(
            """
            /** @constructor @param {string|!Array<!Array<string>>|!Object<string, string>=} init */
            function URLSearchParams(init) {}
            /** @param {string} url @param {!Object<string, string>=} headers */
            function fetchHeaders(url, headers) {}
            /** @const */ var window = {};
            window.URLSearchParams = URLSearchParams;
            window.fetchHeaders = fetchHeaders;
            /** @const */ var globalThis = {};
            globalThis.URLSearchParams = URLSearchParams;
            /** @const */ var self = {};
            self.URLSearchParams = URLSearchParams;
            /** @const */ var ns = {};
            ns.URLSearchParams = URLSearchParams;
            /** @param {!Object<string, string>=} init */
            ns.createParams = function(init) {};
            """);

    // Quoted keys, computed keys, spreads, tuples, strings, and empty literals are allowed.
    testNoWarning(externs, srcs("new URLSearchParams({'u': '1', 'taskId': '2'});"));
    testNoWarning(externs, srcs("const k = 'taskId'; new URLSearchParams({[k]: '2'});"));
    testNoWarning(
        externs, srcs("const other = {'u': '1'}; new URLSearchParams({...other, 'a': '2'});"));
    testNoWarning(externs, srcs("new URLSearchParams([['u', '1'], ['taskId', '2']]);"));
    testNoWarning(externs, srcs("new URLSearchParams('u=1&taskId=2');"));
    testNoWarning(externs, srcs("new URLSearchParams({});"));
    testNoWarning(externs, srcs("new URLSearchParams();"));
    testNoWarning(externs, srcs("fetchHeaders('/api', {'Authorization': 'Bearer x'});"));
    testNoWarning(externs, srcs("ns.createParams({'u': '1'});"));
    testNoWarning(externs, srcs("new ns.URLSearchParams({taskId: '123'});"));

    // Shadowed local variables and parameters are not flagged.
    testNoWarning(
        externs,
        srcs(
            """
            function f(URLSearchParams) {
              URLSearchParams({taskId: '123'});
            }
            """));
    testNoWarning(
        externs,
        srcs(
            """
            function g() {
              const self = {URLSearchParams: function(x) {}};
              self.URLSearchParams({taskId: '123'});
            }
            """));

    // Unquoted keys (including shorthand, getters/setters/methods, and casts) are flagged.
    testWarning(
        externs,
        srcs("new URLSearchParams({taskId: '123', 'u': '456'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId
                """));

    testWarning(
        externs,
        srcs("const taskId = '123'; new URLSearchParams({taskId, u: '456'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId, u
                """));

    testWarning(
        externs,
        srcs("new URLSearchParams({get a() { return '1'; }, set b(v) {}, c() {}});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): a, b, c
                """));

    // Global receivers (window, globalThis, self), optional chaining, and multi-segment qnames.
    testWarning(
        externs,
        srcs("new window.URLSearchParams({taskId: '123'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId
                """));

    testWarning(
        externs,
        srcs("new globalThis.URLSearchParams({taskId: '123'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId
                """));

    testWarning(
        externs,
        srcs("new self.URLSearchParams({taskId: '123'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId
                """));

    testWarning(
        externs,
        srcs("window?.fetchHeaders?.('/api', {Authorization: 'Bearer x'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): Authorization
                """));

    testWarning(
        externs,
        srcs("ns.createParams({taskId: '123'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId
                """));

    // Ternary branches, logical fallbacks, type casts, and explicit argument indices are checked.
    testWarning(
        externs,
        srcs("const cond = true; new URLSearchParams(cond ? {'u': '1'} : {taskId: '2'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId
                """));

    testWarning(
        externs,
        srcs("let params = null; new URLSearchParams(params || {taskId: '123'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId
                """));

    testWarning(
        externs,
        srcs("let fallback = null; new URLSearchParams({taskId: '123'} || fallback);"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId
                """));

    testWarning(
        externs,
        srcs("let headers = null; fetchHeaders('/api', headers ?? {Authorization: 'Bearer x'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): Authorization
                """));

    testWarning(
        externs,
        srcs("let fallback = null; fetchHeaders('/api', {Authorization: 'Bearer x'} ?? fallback);"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): Authorization
                """));

    testWarning(
        externs,
        srcs("new URLSearchParams(/** @type {!Object<string, string>} */ ({taskId: '123'}));"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): taskId
                """));

    testWarning(
        externs,
        srcs("fetchHeaders('/api', {Authorization: 'Bearer x'});"),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage(
                """
                Violation: Quote keys in object literals passed to URLSearchParams.
                Unquoted key(s): Authorization
                """));

    // Invalid requirement specs are rejected.
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnquotedObjectLiteralKeys'
          error_message: 'msg'
        }
        """;
    testError("var x;", CheckConformance.INVALID_REQUIREMENT_SPEC);

    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnquotedObjectLiteralKeys'
          value: 'URLSearchParams:-1'
          error_message: 'msg'
        }
        """;
    testError("var x;", CheckConformance.INVALID_REQUIREMENT_SPEC);

    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnquotedObjectLiteralKeys'
          value: 'URLSearchParams:abc'
          error_message: 'msg'
        }
        """;
    testError("var x;", CheckConformance.INVALID_REQUIREMENT_SPEC);

    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanUnquotedObjectLiteralKeys'
          value: 'foo..bar'
          error_message: 'msg'
        }
        """;
    testError("var x;", CheckConformance.INVALID_REQUIREMENT_SPEC);
  }

  @Test
  public void testInvalidCustomRuleJavaClass() {
    allowSourcelessWarnings();
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$NoSuchClass'
          error_message: 'Should fail'
        }
        """;
    testError(
        "var x;",
        CheckConformance.INVALID_REQUIREMENT_SPEC,
        """
        Invalid requirement. Reason: Unknown conformance rule: com.google.javascript.jscomp.ConformanceRules$NoSuchClass
        Requirement spec:
        error_message: "Should fail"
        type: CUSTOM
        java_class: "com.google.javascript.jscomp.ConformanceRules$NoSuchClass"
        """);
  }

  @Test
  public void testAllCustomRulesRegistered() {
    allowSourcelessWarnings();
    String[] rules = {
      "NoOp",
      "InferredConstCheck",
      "BannedDependency",
      "BannedDependencyRegex",
      "BannedName",
      "BannedProperty",
      "BannedStringRegex",
      "RestrictedNameCall",
      "RestrictedMethodCall",
      "RestrictedPropertyWrite",
      "BannedCodePattern",
      "BanForOf",
      "BanReadableStreamAsyncIteration",
      "RequireUseStrict",
      "BanThrowOfNonErrorTypes",
      "BanNullDeref",
      "BanUnknownThis",
      "BanUnknownDirectThisPropsReferences",
      "BanUnknownTypedClassPropsReferences",
      "BanUnresolvedType",
      "StrictBanUnresolvedType",
      "BanGlobalVars",
      "BannedEnhance",
      "BannedModsRegex",
      "BanCreateElement",
      "BanCreateDom",
      "BanElementSetAttribute",
      "BanSettingAttributes",
      "BanExecCommand",
      "BanStaticThis",
    };
    for (String rule : rules) {
      configuration =
          "requirement: {\n"
              + "  type: CUSTOM\n"
              + "  java_class: 'com.google.javascript.jscomp.ConformanceRules$"
              + rule
              + "'\n"
              + "  error_message: 'msg'\n"
              + "  value: 'value'\n"
              + "}\n";
      try {
        testNoWarning("var x;");
      } catch (RuntimeException e) {
        assertThat(e).hasMessageThat().doesNotContain("Unknown conformance rule");
      } catch (AssertionError e) {
        // Assertions are expected if the rule requires specific values
      }
    }
  }

  @Test
  public void testBannedCodePatternExactMatchesForwardRefResolverPromise() {
    configuration =
        """
        requirement: {
          rule_id: 'gws:return_GoogPromise'
          type: BANNED_CODE_PATTERN
          type_matching_strategy: EXACT
          value: '/** @param {!goog.Promise<?,?>} p */ function template(p) { return p; }'
          error_message: 'Prefer returning PromiseLike/IThenable.'
        }
        """;

    String declarations =
        """
        /** @const */ goog.promise = {};
        /** @interface @template TYPE */
        goog.promise.Resolver = function() {};
        /** @type {!goog.Promise<TYPE>} */
        goog.promise.Resolver.prototype.promise;
        /** @constructor @template TYPE @template RESOLVER_CONTEXT */
        goog.Promise = function(resolver, opt_context) {};
        /** @return {!goog.promise.Resolver<TYPE>} @template TYPE */
        goog.Promise.withResolver = function() {
          return /** @type {!goog.promise.Resolver} */ ({});
        };
        """;

    testWarning(
        declarations
            + """
            function returnsUninferredResolverPromise() {
              const resolver = goog.Promise.withResolver();
              return resolver.promise;
            }
            """,
        CheckConformance.CONFORMANCE_VIOLATION);

    testNoWarning(
        declarations
            + """
            function returnsTypedResolverPromise() {
              const resolver =
                  /** @type {!goog.promise.Resolver<string>} */ (goog.Promise.withResolver());
              return resolver.promise;
            }
            """);

    testWarning(
        declarations
            + """
            function returnsNewPromise() {
              return new goog.Promise(() => {});
            }
            """,
        CheckConformance.CONFORMANCE_VIOLATION);
  }
  @Test
  public void testDeterministicViolationOrderAcrossMultipleRules() {
    configuration =
        """
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'rule1'
        }
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'rule2'
        }
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'rule3'
        }
        requirement: {
          type: BANNED_NAME
          value: 'eval'
          error_message: 'rule4'
        }
        """;

    for (int i = 0; i < 10; i++) {
      test(
          srcs("eval()"),
          expected("eval()"),
          warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: rule4"),
          warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: rule3"),
          warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: rule2"),
          warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: rule1"));
    }
  }

  @Test
  public void testDeterministicViolationOrderAcrossDistinctPreconditions() {
    // Mix rules with distinct Precondition keys (BANNED_PROPERTY, BANNED_PROPERTY_CALL,
    // BANNED_PROPERTY_READ) that all trigger on the same `arguments.callee` GETPROP node,
    // verifying both category key order and within-category rule order follow configuration order
    // (visited in reverse index order by CheckConformance.visit).
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY
          value: 'Arguments.prototype.callee'
          error_message: 'prop1'
        }
        requirement: {
          type: BANNED_PROPERTY_CALL
          value: 'Arguments.prototype.callee'
          error_message: 'call1'
        }
        requirement: {
          type: BANNED_PROPERTY_READ
          value: 'Arguments.prototype.callee'
          error_message: 'read1'
        }
        requirement: {
          type: BANNED_PROPERTY
          value: 'Arguments.prototype.callee'
          error_message: 'prop2'
        }
        requirement: {
          type: BANNED_PROPERTY_CALL
          value: 'Arguments.prototype.callee'
          error_message: 'call2'
        }
        """;

    String code = "function f() { arguments.callee(); }";
    test(
        srcs(code),
        expected(code),
        warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: read1"),
        warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: call2"),
        warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: call1"),
        warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: prop2"),
        warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: prop1"));

    // Reverse the category insertion order to ensure key order reflects config order rather than
    // a fixed hash order.
    configuration =
        """
        requirement: {
          type: BANNED_PROPERTY_READ
          value: 'Arguments.prototype.callee'
          error_message: 'read1'
        }
        requirement: {
          type: BANNED_PROPERTY_CALL
          value: 'Arguments.prototype.callee'
          error_message: 'call1'
        }
        requirement: {
          type: BANNED_PROPERTY
          value: 'Arguments.prototype.callee'
          error_message: 'prop1'
        }
        """;

    test(
        srcs(code),
        expected(code),
        warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: prop1"),
        warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: call1"),
        warning(CheckConformance.CONFORMANCE_VIOLATION).withMessage("Violation: read1"));
  }

  private static final String READABLE_STREAM_EXTERNS =
      EXTERNS
          + """
          /** @type {typeof Symbol} */ Window.prototype.Symbol;
          /** @type {!Window} */ var self;
          /**
           * @constructor
           * @template VALUE
           * @implements {AsyncIterable<VALUE>}
           */
          function ReadableStream() {}
          /**
           * @param {{preventCancel: (boolean|undefined)}=} options
           * @return {!AsyncIteratorIterable<VALUE>}
           */
          ReadableStream.prototype.values = function(options) {};
          /**
           * @param {{preventCancel: (boolean|undefined)}=} options
           * @return {!AsyncIteratorIterable<VALUE>}
           */
          ReadableStream.prototype[Symbol.asyncIterator] = function(options) {};
          /** @return {!Object} */
          ReadableStream.prototype.getReader = function() {};
          """;

  private static final String BAN_READABLE_STREAM_ASYNC_ITER_CONFIG =
      """
      requirement: {
        type: CUSTOM
        java_class: 'com.google.javascript.jscomp.ConformanceRules$BanReadableStreamAsyncIteration'
        value: 'polyfill.streams.async_iterator'
        error_message: 'Require ReadableStream async iterator polyfill'
      }
      """;

  @Test
  public void testBanReadableStreamAsyncIteration_forAwaitOf() {
    configuration = BAN_READABLE_STREAM_ASYNC_ITER_CONFIG;

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            async function f(stream) {
              for await (const chunk of stream) {}
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: Require ReadableStream async iterator polyfill"));

    // Nullable ReadableStream (e.g. with checkTypes suppressed) and subclasses are also flagged.
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /**
             * @param {?ReadableStream<string>} stream
             * @suppress {checkTypes}
             */
            async function f(stream) {
              for await (const chunk of stream) {}
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @extends {ReadableStream<string>} */
            class CustomStream extends ReadableStream {}
            /** @param {!CustomStream} stream */
            async function f(stream) {
              for await (const chunk of stream) {}
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /**
             * @template T
             * @extends {ReadableStream<T>}
             */
            class GenericStream extends ReadableStream {}
            /** @param {!GenericStream<number>} stream */
            async function f(stream) {
              for await (const chunk of stream) {}
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    // Union containing ReadableStream is flagged.
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>|!AsyncIterable<string>} input */
            async function f(input) {
              for await (const chunk of input) {}
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    // for await over stream.values() emits a single violation (for stream.values()).
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            async function f(stream) {
              for await (const chunk of stream.values()) {}
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    // Unbounded @template, non-ReadableStream AsyncIterable, Array, unknown, and all are allowed.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /**
             * @param {!AsyncIterable<string>} iter
             * @param {!Array<string>} arr
             * @param {?} unk
             */
            async function f(iter, arr, unk) {
              for await (const a of iter) {}
              for await (const b of arr) {}
              for await (const c of unk) {}
            }
            /**
             * @param {*} all
             * @suppress {checkTypes}
             */
            async function g(all) {
              for await (const d of all) {}
            }
            /**
             * @template T
             * @param {T} val
             * @suppress {checkTypes}
             */
            async function h(val) {
              for await (const e of val) {}
            }
            """));
  }

  @Test
  public void testBanReadableStreamAsyncIteration_valuesAndSymbolAsyncIterator() {
    configuration = BAN_READABLE_STREAM_ASYNC_ITER_CONFIG;

    // Direct calls, bracket property access, and optional chaining calls.
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return stream.values();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return stream['values']();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {?ReadableStream<string>} stream */
            function f(stream) {
              return stream?.values({preventCancel: true});
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {?ReadableStream<string>} stream */
            function f(stream) {
              return stream?.values?.();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return stream[Symbol.asyncIterator]();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return stream[globalThis.Symbol.asyncIterator]();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return stream[window.Symbol.asyncIterator]();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return stream[self.Symbol.asyncIterator]();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {?ReadableStream<string>} stream */
            function f(stream) {
              return stream?.[Symbol.asyncIterator]();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {?ReadableStream<string>} stream */
            function f(stream) {
              return stream?.[Symbol.asyncIterator]?.();
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    // Prototype method invocation via call/apply/bind and optional call.
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return ReadableStream.prototype.values.call(stream);
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return ReadableStream.prototype[Symbol.asyncIterator].apply(stream, []);
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return ReadableStream.prototype.values.bind(stream);
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              return stream.values?.call(stream);
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    // Feature checks and null/undefined optional chains are allowed.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            function f(stream) {
              const hasValues = typeof stream.values === 'function';
              const hasProtoValues = typeof ReadableStream.prototype.values === 'function';
              const hasProtoIter =
                  typeof ReadableStream.prototype[Symbol.asyncIterator] === 'function';
              if (stream.values && stream[Symbol.asyncIterator]) {
                return hasValues && hasProtoValues && hasProtoIter;
              }
              const n = null;
              n?.values();
              const u = undefined;
              u?.values();
              return false;
            }
            """));

    // Calling .values() on unrelated types is allowed.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!Array<string>} arr */
            function f(arr) {
              return arr.values();
            }
            """));

    // Unrelated ReadableStream methods, non-string-literal computed keys, and non-invocation
    // properties on stream.values are allowed.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /**
             * @param {!ReadableStream<string>} stream
             * @param {string} key
             */
            function f(stream, key) {
              stream.getReader();
              stream[key]();
              stream.values.toString();
            }
            """));
  }

  @Test
  public void testBanReadableStreamAsyncIteration_googRequireDirectAndTransitive() {
    configuration = BAN_READABLE_STREAM_ASYNC_ITER_CONFIG;

    SourceFile polyfill =
        SourceFile.fromCode("polyfill.js", "goog.module('polyfill.streams.async_iterator');");

    // Direct goog.require in goog.module satisfies the rule.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            polyfill,
            SourceFile.fromCode(
                "consumer.js",
                """
                goog.module('app.consumer');
                goog.require('polyfill.streams.async_iterator');
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                  stream.values();
                  stream[Symbol.asyncIterator]();
                }
                """)));

    // Transitive goog.require satisfies the rule.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            polyfill,
            SourceFile.fromCode(
                "middle.js",
                """
                goog.module('app.middle');
                goog.require('polyfill.streams.async_iterator');
                exports.ok = true;
                """),
            SourceFile.fromCode(
                "consumer.js",
                """
                goog.module('app.consumer');
                goog.require('app.middle');
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)));

    // goog.provide consumer and intermediate also satisfy the rule.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            polyfill,
            SourceFile.fromCode(
                "middle.js",
                """
                goog.provide('app.middle');
                goog.require('polyfill.streams.async_iterator');
                """),
            SourceFile.fromCode(
                "consumer.js",
                """
                goog.provide('app.consumer');
                goog.require('app.middle');
                /** @param {!ReadableStream<string>} stream */
                app.consumer.f = async function(stream) {
                  for await (const chunk of stream) {}
                };
                """)));

    // ES6 module using goog.declareModuleId required via goog.require satisfies the rule.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            SourceFile.fromCode(
                "polyfill.js",
                """
                goog.declareModuleId('polyfill.streams.async_iterator');
                export {};
                """),
            SourceFile.fromCode(
                "consumer.js",
                """
                goog.module('app.consumer');
                goog.require('polyfill.streams.async_iterator');
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)));

    // goog.requireType does NOT satisfy the rule (side effect is not loaded).
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            polyfill,
            SourceFile.fromCode(
                "consumer.js",
                """
                goog.module('app.consumer');
                goog.requireType('polyfill.streams.async_iterator');
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    // goog.forwardDeclare does NOT satisfy the rule.
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            polyfill,
            SourceFile.fromCode(
                "consumer.js",
                """
                goog.module('app.consumer');
                goog.forwardDeclare('polyfill.streams.async_iterator');
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    // goog.requireDynamic does NOT satisfy the rule.
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            polyfill,
            SourceFile.fromCode(
                "consumer.js",
                """
                goog.module('app.consumer');
                async function load() {
                  const mod = await goog.requireDynamic('polyfill.streams.async_iterator');
                  return mod;
                }
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    // Sibling file requiring the polyfill does NOT satisfy an unrelated consumer.
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            polyfill,
            SourceFile.fromCode(
                "other.js",
                """
                goog.module('app.other');
                goog.require('polyfill.streams.async_iterator');
                """),
            SourceFile.fromCode(
                "consumer.js",
                """
                goog.module('app.consumer');
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)),
        warning(CheckConformance.CONFORMANCE_VIOLATION));
  }

  @Test
  public void testBanReadableStreamAsyncIteration_es6ImportsAndResolutionModes() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanReadableStreamAsyncIteration'
          value: 'polyfill/streams/async_iterator.js'
          value: 'polyfill.streams.async_iterator'
          error_message: 'Require ReadableStream async iterator polyfill'
        }
        """;

    // Direct and transitive relative ES6 imports satisfy the rule.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            SourceFile.fromCode("polyfill/streams/async_iterator.js", "export {};"),
            SourceFile.fromCode("app/middle.js", "import '../polyfill/streams/async_iterator.js';"),
            SourceFile.fromCode(
                "app/consumer.js",
                """
                import './middle.js';
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)));

    // Absolute ES6 imports (direct and transitive) satisfy the rule.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            SourceFile.fromCode("polyfill/streams/async_iterator.js", "export {};"),
            SourceFile.fromCode("app/middle.js", "import '/polyfill/streams/async_iterator.js';"),
            SourceFile.fromCode(
                "app/consumer.js",
                """
                import '/app/middle.js';
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)));

    // ES6 import of a Closure namespace via goog: specifier satisfies the rule.
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            SourceFile.fromCode("polyfill.js", "goog.module('polyfill.streams.async_iterator');"),
            SourceFile.fromCode(
                "app/consumer.js",
                """
                import 'goog:polyfill.streams.async_iterator';
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)));

    // BROWSER_WITH_TRANSFORMED_PREFIXES resolves transformed prefixes (direct and transitive).
    setModuleResolutionMode(ResolutionMode.BROWSER_WITH_TRANSFORMED_PREFIXES);
    browserResolverPrefixReplacements = ImmutableMap.of("root/", "/");
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            SourceFile.fromCode("polyfill/streams/async_iterator.js", "export {};"),
            SourceFile.fromCode(
                "app/middle.js", "import 'root/polyfill/streams/async_iterator.js';"),
            SourceFile.fromCode(
                "app/consumer.js",
                """
                import 'root/app/middle.js';
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)));
  }

  @Test
  public void testBanReadableStreamAsyncIteration_pathNormalizationAndConfigOptions() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanReadableStreamAsyncIteration'
          value: 'polyfill/streams/async_iterator.js'
          error_message: 'Require ReadableStream async iterator polyfill'
        }
        """;

    // conformanceRemoveRegexFromPath strips build output prefix when matching required paths.
    conformanceRemoveRegexFromPath = Optional.of(Pattern.compile("^out/bin/"));
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            SourceFile.fromCode("out/bin/polyfill/streams/async_iterator.js", "export {};"),
            SourceFile.fromCode(
                "app/consumer.js",
                """
                import '../out/bin/polyfill/streams/async_iterator.js';
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)));

    // Typed interface (.js.i.js) files match the configured .js path.
    conformanceRemoveRegexFromPath = Optional.absent();
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            SourceFile.fromCode(
                "polyfill/streams/async_iterator.js.i.js",
                "goog.module('polyfill.streams.async_iterator');"),
            SourceFile.fromCode(
                "app/consumer.js",
                """
                goog.module('app.consumer');
                goog.require('polyfill.streams.async_iterator');
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)));

    // allowlist and only_apply_to are honored from AbstractRule.
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanReadableStreamAsyncIteration'
          value: 'polyfill.streams.async_iterator'
          only_apply_to: 'checked/'
          allowlist: 'checked/allowed.js'
          error_message: 'Require ReadableStream async iterator polyfill'
        }
        """;
    testNoWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            SourceFile.fromCode(
                "unchecked/file.js",
                """
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """),
            SourceFile.fromCode(
                "checked/allowed.js",
                """
                /** @param {!ReadableStream<string>} stream */
                async function g(stream) {
                  for await (const chunk of stream) {}
                }
                """)));
    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            SourceFile.fromCode(
                "checked/blocked.js",
                """
                /** @param {!ReadableStream<string>} stream */
                async function f(stream) {
                  for await (const chunk of stream) {}
                }
                """)),
        warning(CheckConformance.CONFORMANCE_VIOLATION));

    // When ReadableStream is absent from externs, the rule is a safe no-op.
    configuration = BAN_READABLE_STREAM_ASYNC_ITER_CONFIG;
    testNoWarning(
        externs(EXTERNS),
        srcs(
            """
            /** @param {!Array<string>} arr */
            async function f(arr) {
              for await (const x of arr) {}
              arr.values();
            }
            """));
  }

  @Test
  public void testBanReadableStreamAsyncIteration_emptyValueBansUnconditionally() {
    configuration =
        """
        requirement: {
          type: CUSTOM
          java_class: 'com.google.javascript.jscomp.ConformanceRules$BanReadableStreamAsyncIteration'
          error_message: 'ReadableStream async iteration banned'
        }
        """;

    testWarning(
        externs(READABLE_STREAM_EXTERNS),
        srcs(
            """
            /** @param {!ReadableStream<string>} stream */
            async function f(stream) {
              for await (const chunk of stream) {}
            }
            """),
        warning(CheckConformance.CONFORMANCE_VIOLATION)
            .withMessage("Violation: ReadableStream async iteration banned"));
  }

  @Test
  public void testBanUnknownTypedClassPropsRecordExtendingFunctionPrototype() {
    configuration = config(rule("BanUnknownTypedClassPropsReferences"), "My rule message");
    String externs =
        EXTERNS
            + """

            /** @record @extends {Function} @suppress {checkTypes} */
            function PatchedFunction() {}
            """;
    testWarning(
        externs(externs),
        srcs(
            """
            /**
             * @param {!PatchedFunction} oldFunction
             * @param {!Function} newFunction
             */
            function patchFunction(oldFunction, newFunction) {
              alert(newFunction.prototype);
              alert(oldFunction.prototype);
            }
            """),
        CheckConformance.CONFORMANCE_VIOLATION,
        "Violation: My rule message\nThe property \"prototype\" on type \"PatchedFunction\"");
  }

  @Test
  public void testBanUnknownPropsSkipsTemplatizedTemplateTypeInstance() {
    configuration =
        config(
                rule("BanUnknownDirectThisPropsReferences"),
                "BanUnknownDirectThisPropsReferences Message")
            + config(
                rule("BanUnknownTypedClassPropsReferences"),
                "BanUnknownTypedClassPropsReferences Message");
    testNoWarning(
        """
        /**
         * @template T
         * @param {function(new:T, ...?)} Base
         */
        function createWrapper(Base) {
          return class Wrapper {
            /** @param {?} o */
            constructor(o) {
              this.impl = new Base(o);
              if (!this.impl.r) {}
            }
          };
        }
        """);
  }
}
