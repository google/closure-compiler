/*
 * Copyright 2009 The Closure Compiler Authors.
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

import static com.google.common.base.Preconditions.checkState;
import static com.google.common.truth.Truth.assertThat;
import static com.google.javascript.rhino.testing.NodeSubject.assertNode;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.javascript.rhino.Node;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * @author johnlenz@google.com (John Lenz)
 */
@RunWith(JUnit4.class)
public final class FunctionToBlockMutatorTest {

  private boolean needsDefaultResult;
  private boolean isCallInLoop;

  @Before
  public void setUp() {
    needsDefaultResult = false;
    isCallInLoop = false;
  }

  @Test
  public void testMutateNoReturnWithoutResultAssignment() {
    helperMutate("function foo(){}; foo();", "{}", "foo");
  }

  @Test
  public void testMutateNoReturnWithResultAssignment() {
    needsDefaultResult = true;
    helperMutate("function foo(){}; var result = foo();", "{result = void 0}", "foo");
  }

  @Test
  public void testMutateNoValueReturnWithoutResultAssignment() {
    helperMutate("function foo(){return;}; foo();", "{}", "foo", null);
  }

  @Test
  public void testMutateNoValueReturnWithResultAssignment() {
    helperMutate("function foo(){return;}; var result = foo();", "{result = void 0}", "foo");
  }

  @Test
  public void testMutateValueReturnWithoutResultAssignment() {
    helperMutate("function foo(){return true;}; foo();", "{true;}", "foo", null);
  }

  @Test
  public void testMutateValueReturnWithResultAssignment() {
    needsDefaultResult = true;
    helperMutate("function foo(){return true;}; var x=foo();", "{x=true}", "foo", "x");
  }

  @Test
  public void testMutateWithMultipleReturns() {
    needsDefaultResult = true;
    helperMutate(
        "function foo(){ if (0) {return 0} else {return 1} }; var result=foo();",
        """
        {
          JSCompiler_inline_label_foo_0: {
            if (0) {
              result = 0;
              break JSCompiler_inline_label_foo_0
            } else {
              result = 1;
              break JSCompiler_inline_label_foo_0
            }
            result=void 0
          }
        }
        """,
        "foo");
  }

  @Test
  public void testMutateWithParameters1() {
    // Simple call with useless parameter
    helperMutate("function foo(a){return true;}; foo(x);", "{true}", "foo", null);
  }

  @Test
  public void testMutateWithParameters2() {
    // Simple call with parameter
    helperMutate("function foo(a){return x;}; foo(x);", "{x}", "foo", null);
  }

  @Test
  public void testMutateWithParameters3() {
    // Parameter has side-effects.
    helperMutate(
        "function foo(a){return a;}; function x() { foo(x++); }", //
        "{ x++ }",
        "foo",
        null);
  }

  @Test
  public void testMutate8() {
    // Parameter has side-effects.
    helperMutate(
        "function foo(a){return a+a;}; foo(x++);",
        "{var a$jscomp$inline_0 = x++; a$jscomp$inline_0 + a$jscomp$inline_0;}",
        "foo",
        null);
  }

  @Test
  public void testMutate8_withConstVar() {
    // Parameter has side-effects.
    helperMutate(
        "function foo(/** @const */ a){return a+a;}; foo(x++);",
        "{var a$jscomp$inline_0 = x++; a$jscomp$inline_0 + a$jscomp$inline_0;}",
        "foo",
        null);
  }

  @Test
  public void testMutateInitializeUninitializedVars1() {
    isCallInLoop = true;
    helperMutate(
        "function foo(a){var b;return a;}; foo(1);",
        "{var b$jscomp$inline_1 = void 0; 1;}",
        "foo",
        null);
  }

  @Test
  public void testMutateInitializeUninitializedVars2() {
    helperMutate(
        "function foo(a) {var b; for(b in c)return a;}; foo(1);",
        """
        {
          JSCompiler_inline_label_foo_2:
          {
            var b$jscomp$inline_1;
            for (b$jscomp$inline_1 in c) {
              1;
              break JSCompiler_inline_label_foo_2;
            }
          }
        }
        """,
        "foo",
        null);
  }

  @Test
  public void testMutateInitializeUninitializedVarsNestedFunction() {
    isCallInLoop = true;
    helperMutate(
        """
        function foo(a){
          var b = function(){ var c; };
          return a;
        };
        foo(1);
        """,
        """
        {
          var b$jscomp$inline_1 = function(){ var c$jscomp$inline_2; };
          1;
        }
        """,
        "foo",
        null);
  }

  @Test
  public void testMutateInitializeUninitializedLets1() {
    isCallInLoop = true;
    helperMutate(
        "function foo(a){let b;return a;}; foo(1);",
        "{let b$jscomp$inline_1 = void 0; 1;}",
        "foo",
        null);
  }

  @Test
  public void testMutateInitializeUninitializedLets2() {
    helperMutate(
        "function foo(a) {for(let b in c)return a;}; foo(1);",
        """
        {
          JSCompiler_inline_label_foo_2:
          {
            for (let b$jscomp$inline_1 in c) {
              1;
              break JSCompiler_inline_label_foo_2;
            }
          }
        }
        """,
        "foo",
        null);
  }

  @Test
  public void testMutateInitializeUninitializedVarInLoop() {
    isCallInLoop = true;
    // Demonstrates that `b` should be initialized to `undefined` because
    // it is used in a loop.
    helperMutate(
        """
        function foo(a) {
          for (var i = 0; i < 10; i++) {
            var b;
            return a;
          }
        }
        foo(1);
        """,
        """
        {
          JSCompiler_inline_label_foo_3:
          {
            var b$jscomp$inline_2 = void 0;
            var i$jscomp$inline_1 = 0;
            for (; i$jscomp$inline_1 < 10; i$jscomp$inline_1++) {
              1;
              break JSCompiler_inline_label_foo_3;
            }
          }
        }
        """,
        "foo",
        null);
  }

  @Test
  public void testMutateInitializedVarInLoop() {
    isCallInLoop = true;
    // Demonstrates that b's initializer should not be hoisted out of the loop or
    // lost when "foo" is inlined into the body of a loop
    helperMutate(
        """
        function foo(a) {
          for (var i = 0; i < 10; i++) {
            var b = 1;
            return a;
          }
        }
        foo(1);
        """,
        """
        {
          JSCompiler_inline_label_foo_3:
          {
            var b$jscomp$inline_2 = void 0;
            var i$jscomp$inline_1 = 0;
            for (; i$jscomp$inline_1 < 10; i$jscomp$inline_1++) {
              b$jscomp$inline_2 = 1;
              1;
              break JSCompiler_inline_label_foo_3;
            }
          }
        }
        """,
        "foo",
        null);
  }

  @Test
  public void testMutateCallInLoopVars1() {
    String src =
        """
        function foo(a) {
          var B = bar();
          a;
        };
        foo(1);
        """;

    // baseline: outside a loop, the constant remains constant.
    isCallInLoop = false;
    helperMutate(src, "{var B$jscomp$inline_1 = bar(); 1;}", "foo", null);
    // ... in a loop, the constant-ness is removed.
    // TODO(johnlenz): update this test to look for the const annotation.
    isCallInLoop = true;
    helperMutate(src, "{var B$jscomp$inline_1 = bar(); 1;}", "foo", null);
  }

  // TODO(b/589806200): Remove once FunctionToBlockMutator / MakeDeclaredNamesUnique preserve
  // IS_CONSTANT_NAME on immutable bindings and rewritten const function declarations.
  private void assertHelperMutateThrows(
      String input, String expected, String fnName, @Nullable String resultName, String error) {
    RuntimeException e =
        assertThrows(
            RuntimeException.class, () -> helperMutate(input, expected, fnName, resultName));
    assertThat(e).hasMessageThat().contains(error);
  }

  @Test
  public void testMutateCallInLoopConst() {
    isCallInLoop = true;
    // TODO(b/589806200): Inlining `const` into a loop currently strips IS_CONSTANT_NAME.
    assertHelperMutateThrows(
        """
        function foo(a) {
          const v = bar(a);
          return v;
        }
        for (let i = 0; i < 10; i++) {
          foo(i);
        }
        """,
        "{const v$jscomp$inline_1 = bar(i); v$jscomp$inline_1;}",
        "foo",
        null,
        "Should be const but not marked as const.");
  }

  @Test
  public void testMutateCallInLoopConstDestructuring() {
    isCallInLoop = true;
    // TODO(b/589806200): Inlining destructuring `const` into a loop currently strips
    // IS_CONSTANT_NAME.
    assertHelperMutateThrows(
        """
        function foo(obj) {
          const {a, b} = obj;
          return a + b;
        }
        for (let i = 0; i < 10; i++) {
          foo(items[i]);
        }
        """,
        """
        {
          const {a: a$jscomp$inline_1, b: b$jscomp$inline_2} = items[i];
          a$jscomp$inline_1 + b$jscomp$inline_2;
        }
        """,
        "foo",
        null,
        "Should be const but not marked as const.");
  }

  @Test
  public void testMutateCallInLoopNamedFunctionExpression() {
    isCallInLoop = true;
    // TODO(b/589806200): Inlining a named function expression into a loop currently strips
    // IS_CONSTANT_NAME from its self-binding.
    assertHelperMutateThrows(
        """
        function foo() {
          var f = function self() { return self; };
          return f;
        }
        for (let i = 0; i < 10; i++) {
          foo();
        }
        """,
        """
        {
          var f$jscomp$inline_0 = function self$jscomp$inline_1() {
            return self$jscomp$inline_1;
          };
          f$jscomp$inline_0;
        }
        """,
        "foo",
        null,
        "Should be const but not marked as const.");
  }

  @Test
  public void testMutateCallInLoopForOfConst() {
    isCallInLoop = true;
    // TODO(b/589806200): Inlining `for (const ... of ...)` into a loop currently strips
    // IS_CONSTANT_NAME.
    assertHelperMutateThrows(
        """
        function foo(arr) {
          let sum = 0;
          for (const x of arr) {
            sum += x;
          }
          return sum;
        }
        for (let i = 0; i < 10; i++) {
          foo(items[i]);
        }
        """,
        """
        {
          let sum$jscomp$inline_1 = 0;
          for (const x$jscomp$inline_2 of items[i]) {
            sum$jscomp$inline_1 = sum$jscomp$inline_1 + x$jscomp$inline_2;
          }
          sum$jscomp$inline_1;
        }
        """,
        "foo",
        null,
        "Should be const but not marked as const.");
  }

  @Test
  public void testMutateConstFunctionDeclarationPreservesIsConstantName() {
    isCallInLoop = false;
    // TODO(b/589806200): rewriteFunctionDeclarations leaves IS_CONSTANT_NAME off the synthesized
    // `var` name, causing inconsistent constness between declaration and reference.
    assertHelperMutateThrows(
        """
        function foo() {
          /** @const */
          function g() {}
          return g();
        }
        foo();
        """,
        """
        {
          var g$jscomp$inline_0 = function() {};
          g$jscomp$inline_0();
        }
        """,
        "foo",
        null,
        "The name g$jscomp$inline_0 is not consistently annotated as constant.");
  }

  @Test
  public void testMutateCallInLoopFinalFunctionDeclaration() {
    isCallInLoop = true;
    // TODO(b/589806200): Inlining a `@final` function declaration into a loop currently strips
    // IS_CONSTANT_NAME from both the declaration and its references.
    helperMutate(
        """
        function foo() {
          /** @final */
          function g() {}
          return g();
        }
        for (let i = 0; i < 10; i++) {
          foo();
        }
        """,
        """
        {
          var g$jscomp$inline_0 = function() {};
          g$jscomp$inline_0();
        }
        """,
        "foo",
        null,
        result -> assertConstantNameFlag(result, "g$jscomp$inline_0", false));
  }

  @Test
  public void testMutateCallInLoopFinalVar() {
    isCallInLoop = true;
    // TODO(b/589806200): Inlining a `@final` var declaration into a loop currently strips
    // IS_CONSTANT_NAME from both the declaration and its references.
    helperMutate(
        """
        function foo() {
          /** @final */
          var C = function() {};
          return C;
        }
        for (let i = 0; i < 10; i++) {
          foo();
        }
        """,
        """
        {
          var C$jscomp$inline_0 = function() {};
          C$jscomp$inline_0;
        }
        """,
        "foo",
        null,
        result -> assertConstantNameFlag(result, "C$jscomp$inline_0", false));
  }

  @Test
  public void testMutateFunctionDefinition() {
    // Function declarations are rewritten as function expressions.
    helperMutate(
        "function foo(a){function g(){}}; foo(1);",
        "{var g$jscomp$inline_1 = function() {};}",
        "foo",
        null);
  }

  @Test
  public void testMutateFunctionDefinitionHoisting() {
    helperMutate(
        """
        function foo(a){
          var b = g(a);
          function g(c){ return c; }
          var c = i();
          function h(){}
          function i(){}
        }
        foo(1);
        """,
        """
        {
          var g$jscomp$inline_1 = function(c$jscomp$inline_6) {return c$jscomp$inline_6};
          var h$jscomp$inline_2 = function(){};
          var i$jscomp$inline_3 = function(){};
          var b$jscomp$inline_4 = g$jscomp$inline_1(1);
          var c$jscomp$inline_5 = i$jscomp$inline_3();
        }
        """,
        "foo",
        null);
  }

  private void validateSourceInfo(Compiler compiler, Node subtree) {
    new SourceInfoCheck(compiler).setCheckSubTree(subtree);
    assertThat(compiler.getErrors()).isEmpty();
  }

  public void helperMutate(String code, String expectedResult, String fnName) {
    helperMutate(code, expectedResult, fnName, "result");
  }

  public void helperMutate(
      String code, String expectedResult, String fnName, @Nullable String resultName) {
    helperMutate(code, expectedResult, fnName, resultName, result -> {});
  }

  private void helperMutate(
      String code,
      String expectedResult,
      String fnName,
      @Nullable String resultName,
      Consumer<Node> resultValidator) {
    final Compiler compiler = new Compiler();
    compiler.initCompilerOptionsIfTesting();
    final FunctionToBlockMutator mutator =
        new FunctionToBlockMutator(compiler, compiler.getUniqueNameIdSupplier());

    compiler.init(
        ImmutableList.of(),
        ImmutableList.of(SourceFile.fromCode("[testcode]", code)),
        compiler.getOptions());
    compiler.parse();
    Node script = compiler.getRoot().getSecondChild().getFirstChild();

    Node externs = compiler.getExternsRoot();
    Node js = compiler.getJsRoot();

    Normalize.createNormalizeForOptimizations(compiler).process(externs, js);
    GatherGetterAndSetterProperties.update(compiler, externs, js);
    new GatherExternProperties(compiler, GatherExternProperties.Mode.CHECK_AND_OPTIMIZE)
        .process(externs, js);
    new PureFunctionIdentifier.Driver(compiler).process(externs, js);

    final Node fnNode = findFunction(script, fnName);

    Node expectedRoot = compiler.parseTestCode(expectedResult);
    checkState(compiler.getErrorCount() == 0);
    final Node expected = expectedRoot.getFirstChild();

    // inline tester
    Method tester =
        (NodeTraversal t, Node n, Node parent) -> {
          Node result =
              mutator.mutate(fnName, fnNode, n, resultName, needsDefaultResult, isCallInLoop);
          validateSourceInfo(compiler, result);
          assertNode(result).usingSerializer(compiler::toSource).isEqualTo(expected);
          resultValidator.accept(result);

          n.replaceWith(result);
          new ValidityCheck.VerifyConstants(compiler, false).process(externs, js);
          Normalize.builder(compiler).assertOnChange(true).build().process(externs, js);
          result.replaceWith(n);

          return true;
        };

    TestCallback test = new TestCallback(fnName, tester);
    NodeTraversal.traverse(compiler, script, test);
  }

  private static void assertConstantNameFlag(Node root, String name, boolean expectedConst) {
    List<Node> matches = new ArrayList<>();
    collectNameNodes(root, name, matches);
    assertThat(matches).isNotEmpty();
    for (Node match : matches) {
      assertThat(match.getBooleanProp(Node.IS_CONSTANT_NAME)).isEqualTo(expectedConst);
    }
  }

  private static void collectNameNodes(Node n, String name, List<Node> out) {
    if (n.isName() && name.equals(n.getString())) {
      out.add(n);
    }
    for (Node c = n.getFirstChild(); c != null; c = c.getNext()) {
      collectNameNodes(c, name, out);
    }
  }

  @FunctionalInterface
  private interface Method {
    boolean call(NodeTraversal t, Node n, Node parent);
  }

  static class TestCallback implements NodeTraversal.Callback {

    private final String callname;
    private final Method method;
    private boolean complete = false;

    TestCallback(String callname, Method method) {
      this.callname = callname;
      this.method = method;
    }

    @Override
    public boolean shouldTraverse(NodeTraversal nodeTraversal, Node n, Node parent) {
      return !complete;
    }

    @Override
    public void visit(NodeTraversal t, Node n, Node parent) {
      if (n.isCall()) {
        Node first = n.getFirstChild();
        if (first.isName() && first.getString().equals(callname)) {
          complete = method.call(t, n, parent);
        }
      }

      if (parent == null) {
        assertThat(complete).isTrue();
      }
    }
  }

  private static Node findFunction(Node n, String name) {
    if (n.isFunction()) {
      if (n.getFirstChild().getString().equals(name)) {
        return n;
      }
    }

    for (Node c = n.getFirstChild(); c != null; c = c.getNext()) {
      Node result = findFunction(c, name);
      if (result != null) {
        return result;
      }
    }

    return null;
  }
}
