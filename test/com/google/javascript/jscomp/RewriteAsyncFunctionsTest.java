/*
 * Copyright 2016 The Closure Compiler Authors.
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
import static com.google.javascript.jscomp.testing.CodeSubTree.findClassDefinition;
import static com.google.javascript.rhino.testing.NodeSubject.assertNode;
import static org.junit.Assert.assertThrows;

import com.google.common.base.Throwables;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.javascript.jscomp.AbstractCompiler.LifeCycleStage;
import com.google.javascript.jscomp.CompilerOptions.LanguageMode;
import com.google.javascript.jscomp.colors.Color;
import com.google.javascript.jscomp.colors.ColorId;
import com.google.javascript.jscomp.colors.StandardColors;
import com.google.javascript.jscomp.js.RuntimeJsLibManager.RuntimeLibraryMode;
import com.google.javascript.jscomp.testing.CodeSubTree;
import com.google.javascript.jscomp.testing.TestExternsBuilder;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.StaticScope;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class RewriteAsyncFunctionsTest extends CompilerTestCase {

  private static final String EXTERNS_BASE =
      new TestExternsBuilder().addArguments().addJSCompLibraries().build();

  private static final ImmutableMap<String, String> REPLACEMENTS_MAP =
      ImmutableMap.of(
          "ASYNC_THIS",
          "$jscomp$async$this$",
          "ASYNC_ARGUMENTS",
          "$jscomp$async$arguments$",
          "ASYNC_NEW_TARGET",
          "$jscomp$async$new$target$",
          "ASYNC_SUPER_GET",
          "$jscomp$async$super$get$");

  public RewriteAsyncFunctionsTest() {
    super(EXTERNS_BASE);
  }

  @Before
  public void customSetUp() throws Exception {
    setLanguageOut(LanguageMode.ECMASCRIPT3);
    enableTypeCheck();
    enableNormalize();
    enableTypeInfoValidation();
    replaceTypesWithColors();
    enableMultistageCompilation();
    setGenericNameReplacements(REPLACEMENTS_MAP);
  }

  @Override
  protected CompilerPass getProcessor(Compiler compiler) {
    PhaseOptimizer optimizer = new PhaseOptimizer(compiler, null);
    optimizer.addOneTimePass(
        makePassFactory(
            "injectTranspilationRuntimeLibraries", InjectTranspilationRuntimeLibraries::new));
    optimizer.addOneTimePass(
        makePassFactory("rewriteAsyncFunctions", RewriteAsyncFunctions::create));
    return optimizer;
  }

  private final Color getGlobalColor(ColorId colorId) {
    return getLastCompiler().getColorRegistry().get(colorId);
  }

  private final Color getGlobalInstanceColor(String globalClassName) {
    return Color.createUnion(
        findClassDefinition(getLastCompiler(), globalClassName)
            .getRootNode()
            .getColor()
            .getInstanceColors());
  }

  @Test
  public void testDefaultParameterUsingThis() {
    test(
        """
        class X {
          /**
           * @param {number} a
           */
          constructor(a) {
            /** @const */ this.a = a;
          }
          /**
           * @param {number} b
           * @return {!Promise<number>}
           */
          async m(b = this.a) {
              return this.a + b;
          }
        }
        """,
        """
        class X {
          constructor(a) {
            /** @const */ this.a = a;
          }
          m(b = this.a) { // this in parameter default value doesn't get changed
            const ASYNC_THIS$3 = this;
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                    return ASYNC_THIS$3.a + b;
                });
          }
        }
        """);

    Color classXInstanceType = getGlobalInstanceColor("X");

    ImmutableList<Node> thisAliasNameReferences =
        findClassDefinition(getLastCompiler(), "X")
            .findMethodDefinition("m")
            .findMatchingQNameReferences("$jscomp$async$this$m1146332801$3");
    assertThat(thisAliasNameReferences).hasSize(2);

    // const ASYNC_THIS$3 = this;
    // confirm that `this` and `ASYNC_THIS$3` nodes have the right types in
    // declaration
    Node aliasDeclarationReference = thisAliasNameReferences.get(0);
    assertNode(aliasDeclarationReference).hasColorThat().isEqualTo(classXInstanceType);
    Node thisNode = aliasDeclarationReference.getOnlyChild();
    assertNode(thisNode).isThis().hasColorThat().isEqualTo(classXInstanceType);

    // make sure the single reference to ASYNC_THIS$3 has the right type
    assertNode(thisAliasNameReferences.get(1)).hasColorThat().isEqualTo(classXInstanceType);
  }

  @Test
  public void testInnerArrowFunctionUsingThis() {
    test(
        """
        class X {
          async m() {
            return new Promise((resolve, reject) => {
              return this;
            });
          }
        }
        """,
        """
        class X {
          m() {
            const ASYNC_THIS$1 = this;
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return new Promise((resolve, reject) => {
                    return ASYNC_THIS$1;
                  });
                });
          }
        }
        """);

    Color classXInstanceType = getGlobalInstanceColor("X");

    ImmutableList<Node> thisAliasNameReferences =
        findClassDefinition(getLastCompiler(), "X")
            .findMethodDefinition("m")
            .findMatchingQNameReferences("$jscomp$async$this$m1146332801$1");
    assertThat(thisAliasNameReferences).hasSize(2);

    // const ASYNC_THIS$1 = this;
    // confirm that `this` and `ASYNC_THIS$1` nodes have the right types in
    // declaration
    Node aliasDeclarationReference = thisAliasNameReferences.get(0);
    assertNode(aliasDeclarationReference).hasColorThat().isEqualTo(classXInstanceType);
    Node thisNode = aliasDeclarationReference.getOnlyChild();
    assertNode(thisNode).isThis().hasColorThat().isEqualTo(classXInstanceType);

    // make sure the single reference to ASYNC_THIS$1 has the right type
    assertNode(thisAliasNameReferences.get(1)).hasColorThat().isEqualTo(classXInstanceType);
  }

  @Test
  public void testInnerSuperCall() {
    test(
        externs(new TestExternsBuilder().addPromise().addJSCompLibraries().build()),
        srcs(
            """
            class A {
              m() {
                return Promise.resolve(this);
              }
            }
            class X extends A {
              async m() {
                return super.m();
              }
            }
            """),
        expected(
            """
            class A {
              m() {
                return Promise.resolve(this);
              }
            }
            class X extends A {
              m() {
                const ASYNC_THIS$3 = this;
                const ASYNC_SUPER_GET$5$m = () => {
                  return super.m;
                };
                return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                    function* () {
                      return ASYNC_SUPER_GET$5$m().call(ASYNC_THIS$3);
                    });
              }
            }
            """));

    Color classAInstanceType = getGlobalInstanceColor("A");
    // type of A.prototype.m
    Color classAPropertyMType =
        findClassDefinition(getLastCompiler(), "A")
            .findMethodDefinition("m")
            .getRootNode()
            .getColor();

    CodeSubTree classXMethodMDefinition =
        findClassDefinition(getLastCompiler(), "X").findMethodDefinition("m");

    // Check type information on wrapper function for `super.m`
    ImmutableList<Node> superMethodWrapperNameNodes =
        classXMethodMDefinition.findMatchingQNameReferences(
            "$jscomp$async$super$get$m1146332801$5$m");
    // one declaration and one reference
    assertThat(superMethodWrapperNameNodes).hasSize(2);

    // first name node is declaration
    // const ASYNC_SUPER_GET$m = () => super.m;
    Node wrapperDeclarationNameNode = superMethodWrapperNameNodes.get(0);
    Node wrapperArrowFunction = wrapperDeclarationNameNode.getOnlyChild();
    // optimization colors don't track function signatures
    assertNode(wrapperArrowFunction)
        .isArrowFunction()
        .hasColorThat()
        .isEqualTo(StandardColors.TOP_OBJECT);
    // wrapper function variable has type matching the function itself
    Color wrapperArrowColor = wrapperArrowFunction.getColor();
    assertNode(wrapperDeclarationNameNode).hasColorThat().isEqualTo(wrapperArrowColor);

    // get `super.m` from `() => `super.m`
    Node superDotM = wrapperArrowFunction.getLastChild().getFirstFirstChild();
    assertNode(superDotM)
        .matchesQualifiedName("super.m")
        .hasColorThat()
        .isEqualTo(classAPropertyMType);
    Node superNode = superDotM.getFirstChild();
    assertNode(superNode).isSuper().hasColorThat().isEqualTo(classAInstanceType);

    // second name node is reference
    // return ASYNC_SUPER_GET$m().call(ASYNC_THIS$1);
    Node wrapperReferenceNameNode = superMethodWrapperNameNodes.get(1);
    // optimization colors don't track function signatures
    assertNode(wrapperArrowFunction).hasColorThat().isEqualTo(StandardColors.TOP_OBJECT);
    // `ASYNC_SUPER_GET$m()`
    Node wrapperCallNode = wrapperReferenceNameNode.getParent();
    assertNode(wrapperCallNode).isCall().hasColorThat().isEqualTo(classAPropertyMType);

    // `ASYNC_SUPER_GET$m().call(ASYNC_THIS$1)`
    Node methodCallNode = wrapperCallNode.getGrandparent();
    // optimization colors don't track .call types
    assertNode(methodCallNode).isCall().hasColorThat().isEqualTo(StandardColors.UNKNOWN);
  }

  @Test
  public void testInnerSuperTaggedTemplateLiteral() {
    test(
        externs(new TestExternsBuilder().addPromise().addJSCompLibraries().build()),
        srcs(
            """
            class A {
              m(strings, ...values) {
                return Promise.resolve(this);
              }
            }
            class X extends A {
              async m() {
                return super.m`<p>hello</p>`;
              }
            }
            """),
        expected(
            """
            class A {
              m(strings, ...values) {
                return Promise.resolve(this);
              }
            }
            class X extends A {
              m() {
                const ASYNC_THIS$3 = this;
                const ASYNC_SUPER_GET$5$m = () => {
                  return super.m;
                };
                return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                    function* () {
                      return ASYNC_SUPER_GET$5$m().bind(ASYNC_THIS$3)`<p>hello</p>`;
                    });
              }
            }
            """));
  }

  @Test
  public void testInnerSuperReference() {
    test(
        externs(new TestExternsBuilder().addFunction().addJSCompLibraries().build()),
        srcs(
            """
            class A {
              m() {
                return this;
              }
            }
            class X extends A {
              async m() {
                const tmp = super.m;
                return tmp.call(null);
              }
            }
            """),
        expected(
            """
            class A {
              m() {
                return this;
              }
            }
            class X extends A {
              m() {
                const ASYNC_SUPER_GET$5$m = () => {
                  return super.m;
                };
                return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                    function* () {
                      const tmp = ASYNC_SUPER_GET$5$m();
            // type of tmp will indicate it requires `this` be provided, but will allow null.
                      return tmp.call(null);
                    });
              }
            }
            """));

    // type of A.prototype.m
    Color classAPropertyMType =
        findClassDefinition(getLastCompiler(), "A")
            .findMethodDefinition("m")
            .getRootNode()
            .getColor();
    Color classAInstanceType = getGlobalInstanceColor("A");

    CodeSubTree classXMethodMDefinition =
        findClassDefinition(getLastCompiler(), "X").findMethodDefinition("m");

    // Check type information on wrapper function for `super.m`
    ImmutableList<Node> superMethodWrapperNameNodes =
        classXMethodMDefinition.findMatchingQNameReferences(
            "$jscomp$async$super$get$m1146332801$5$m");
    // one declaration and one reference
    assertThat(superMethodWrapperNameNodes).hasSize(2);

    // first name node is declaration
    // const ASYNC_SUPER_GET$m = () => super.m;
    Node wrapperDeclarationNameNode = superMethodWrapperNameNodes.get(0);
    // arrow function has a Color representing a object
    Node wrapperArrowFunction = wrapperDeclarationNameNode.getOnlyChild();
    assertNode(wrapperArrowFunction)
        .isArrowFunction()
        .hasColorThat()
        .isEqualTo(StandardColors.TOP_OBJECT);
    // wrapper function variable has type matching the function itself
    Color wrapperArrowColor = wrapperArrowFunction.getColor();
    assertNode(wrapperDeclarationNameNode).hasColorThat().isEqualTo(wrapperArrowColor);

    // get `super.m` from `() => `super.m`
    Node superDotM = wrapperArrowFunction.getLastChild().getFirstFirstChild();
    assertNode(superDotM)
        .matchesQualifiedName("super.m")
        .hasColorThat()
        .isEqualTo(classAPropertyMType);
    Node superNode = superDotM.getFirstChild();
    assertNode(superNode).hasColorThat().isEqualTo(classAInstanceType);

    // second name node is reference
    // const tmp = ASYNC_SUPER_GET$m();
    Node wrapperReferenceNameNode = superMethodWrapperNameNodes.get(1);
    // optimization colors don't track function signatures
    assertNode(wrapperReferenceNameNode).hasColorThat().isEqualTo(StandardColors.TOP_OBJECT);
    // `ASYNC_SUPER_GET$m()`
    Node wrapperCallNode = wrapperReferenceNameNode.getParent();
    assertNode(wrapperCallNode).isCall().hasColorThat().isEqualTo(classAPropertyMType);
  }

  @Test
  public void testMultipleSuperAccessesInAsyncFunction_havingNonIdenticalUnknownTypes() {
    test(
        """
        class UpdatingElement {
          getUpdateComplete() {
          }
        }

        class TextFieldBase extends UpdatingElement {
          async _getUpdateComplete() {
            if (super.getUpdateComplete) { // `?` type
              await super.getUpdateComplete(); // `??` type
            }
          }
        }
        """,
        """
        class UpdatingElement {
          getUpdateComplete() {
          }
        }
        class TextFieldBase extends UpdatingElement {
          _getUpdateComplete() {
            const ASYNC_THIS$3 = this;
            const ASYNC_SUPER_GET$5$getUpdateComplete = () => {
              return super.getUpdateComplete;
            };
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(function*() {
              if (ASYNC_SUPER_GET$5$getUpdateComplete()) {
                yield ASYNC_SUPER_GET$5$getUpdateComplete().call(ASYNC_THIS$3);
              }
            });
          }
        }
        """);
  }

  @Test
  public void testNestedArrowFunctionUsingThis() {
    test(
        """
        class X {
          m() {
            return async () => (() => this);
          }
        }
        """,
        """
        class X {
          m() {
            return () => {
              const ASYNC_THIS$3 = this;
              return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                  function* () {
                    return () => {
                      return ASYNC_THIS$3;
                    };
                  })
            }
          }
        }
        """);
  }

  @Test
  public void testInnerArrowFunctionUsingArguments() {
    test(
        externs(new TestExternsBuilder().addArguments().addJSCompLibraries().build()),
        srcs(
            """
            class X {
              async m() {
                return new Promise((resolve, reject) => {
                  return arguments;
                });
              }
            }
            """),
        expected(
            """
            class X {
              m() {
                const ASYNC_ARGUMENTS$1 = arguments;
                return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                    function* () {
                      return new Promise((resolve, reject) => {
                        return ASYNC_ARGUMENTS$1
                      });
                    });
              }
            }
            """));

    ImmutableList<Node> argumentsAliasRefs =
        findClassDefinition(getLastCompiler(), "X")
            .findMethodDefinition("m")
            .findMatchingQNameReferences("$jscomp$async$arguments$m1146332801$1");
    assertThat(argumentsAliasRefs).hasSize(2); // one declaration and 1 use

    Color argumentsColor = getGlobalColor(StandardColors.ARGUMENTS_ID);

    // declaration reference
    // const ASYNC_ARGUMENTS$1 = arguments;
    Node argumentsAliasDeclaration = argumentsAliasRefs.get(0);
    Node argumentsValue = argumentsAliasDeclaration.getOnlyChild();
    assertNode(argumentsValue)
        .matchesQualifiedName("arguments")
        .hasColorThat()
        .isEqualTo(argumentsColor);
    assertNode(argumentsAliasDeclaration)
        .matchesQualifiedName("$jscomp$async$arguments$m1146332801$1")
        .hasColorThat()
        .isEqualTo(argumentsColor);

    // usage reference
    // return ASYNC_ARGUMENTS$1;
    Node argumentsAliasUsage = argumentsAliasRefs.get(1);
    assertNode(argumentsAliasUsage)
        .matchesQualifiedName("$jscomp$async$arguments$m1146332801$1")
        .hasColorThat()
        .isEqualTo(argumentsColor);
  }

  @Test
  public void testAwaitReplacement() {
    test(
        "async function foo(promise) { return await promise; }",
        """
        function foo(promise) {
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return yield promise;
                });
        }
        """);
  }

  @Test
  public void testArgumentsReplacement_topLevelCode() {
    testSame("arguments;");
  }

  @Test
  public void testArgumentsReplacement_normalFunction() {
    testSame("function f(a, b, ...rest) { return arguments.length; }");
  }

  @Test
  public void testArgumentsReplacement_asyncFunction() {
    test(
        "async function f(a, b, ...rest) { return arguments.length; }",
        """
        function f(a, b, ...rest) {
          const ASYNC_ARGUMENTS$1 = arguments;
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return ASYNC_ARGUMENTS$1.length; // arguments replaced
                });
        }
        """);
  }

  @Test
  public void testArgumentsReplacement_asyncClosure() {
    test(
        """
        function outer() {
          /**
           * @param {...?} varArgs
           * @return {!Promise<number>}
           */
          async function f(varArgs) { return arguments.length; }
          return f(arguments)
        }
        """,
        """
        function outer() {
          function f(varArgs) {
            const ASYNC_ARGUMENTS$3 = arguments;
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return ASYNC_ARGUMENTS$3.length; // arguments replaced
                });
          }
          return f(arguments) // unchanged
        }
        """);
  }

  @Test
  public void testArgumentsReplacement_normalClosureInAsync() {
    test(
        externs(new TestExternsBuilder().addFunction().addJSCompLibraries().build()),
        srcs(
            """
            async function a() {
              function inner() {
                return arguments.length;
              }
              return inner.apply(undefined, arguments); // this should get replaced
            }
            """),
        expected(
            """
            function a() {
              const ASYNC_ARGUMENTS$1 = arguments;
                return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                    function* () {
                      function inner() {
                        return arguments.length; // unchanged
                      }
                      return inner.apply(undefined, ASYNC_ARGUMENTS$1);
                    });
            }
            """));
  }

  @Test
  public void testClassMethod() {
    test(
        """
        class A {
          /**
           * @param {number} x
           */
          constructor(x) {
            /** @type {number} */ this.x = x;
          }
          async f() {
            return this.x;
          }
        }
        """,
        """
        class A {
          constructor(x) {
            this.x = x;
          }
          f() {
            const ASYNC_THIS$3 = this;
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function *() {
                  return ASYNC_THIS$3.x; // this replaced
                });
          }
        }
        """);
  }

  @Test
  public void testAsyncClassMethodWithAsyncArrow() {
    test(
        externs(new TestExternsBuilder().addConsole().addJSCompLibraries().build()),
        srcs(
            """
            class A {
              async f() {
                let g = async () => { console.log(this, arguments); };
                g();
              }
            }
            """),
        expected(
            """
            class A {
              f() {
                const ASYNC_THIS$1 = this;
                const ASYNC_ARGUMENTS$1 = arguments;
                  return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                      function *() {
                        let g = () => {
                          return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                              function *() {
                                console.log(ASYNC_THIS$1, ASYNC_ARGUMENTS$1);
                              });
                        };
                        g();
                      });
              }
            }
            """));
  }

  @Test
  public void testNonAsyncClassMethodWithAsyncArrow() {
    test(
        externs(new TestExternsBuilder().addConsole().addJSCompLibraries().build()),
        srcs(
            """
            class A {
              f() {
                let g = async () => { console.log(this, arguments); };
                g();
              }
            }
            """),
        expected(
            """
            class A {
              f() {
                let g = () => {
                  const ASYNC_THIS$3 = this;
                  const ASYNC_ARGUMENTS$3 = arguments;
                  return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                      function *() {
                        console.log(ASYNC_THIS$3, ASYNC_ARGUMENTS$3);
                      });
                };
                g();
              }
            }
            """));
  }

  @Test
  public void testArrowFunctionExpressionBody() {
    test(
        "let f = async () => 1;",
        """
        let f = () => {
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return 1;
                });
        }
        """);
  }

  @Test
  public void testGlobalScopeArrowFunctionRefersToThis() {
    test(
        "let f = async () => this;",
        """
        let f = () => {
            const ASYNC_THIS$1 = this;
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return ASYNC_THIS$1;
                });
        }
        """);
  }

  @Test
  public void testGlobalScopeAsyncArrowFunctionDefaultParamValueRefersToThis() {
    test(
        "let f = async (t = this) => t;",
        """
        let f = (t = this) => {
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return t;
                });
        }
        """);
  }

  @Test
  public void testNestedAsyncArrowFunctionDefaultParamValueRefersToThis() {
    test(
        """
        let f = async function(outerT = this) {
          return async (t = this) => t;
        };
        """,
        """
        let f = function(outerT = this) {
          const ASYNC_THIS$1 = this;
          return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
              function* () {
        // `this` is aliased here
                return (t = ASYNC_THIS$1) => {
                  return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                      function* () {
                        return t;
                      });
                };
              });
        };
        """);
  }

  @Test
  public void testSuperPropAssignment() {
    testError(
        """
        class A {}
        class B extends A {
          async f() {
            super.x = 5;
          }
        }
        """,
        TranspilationUtil.CANNOT_CONVERT_YET,
        "Transpilation of 'assignment to super property' is not yet implemented.");
  }

  @Test
  public void testAsyncArrowUsingNewTargetInConstructor() {
    test(
        """
        class X {
          constructor() {
            const f = async () => {
              return new.target;
            };
          }
        }
        """,
        """
        class X {
          constructor() {
            const f = () => {
              const ASYNC_NEW_TARGET$3 = new.target;
              return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                  function* () {
                    return ASYNC_NEW_TARGET$3;
                  });
            };
          }
        }
        """);
  }

  @Test
  public void testAsyncArrowUsingNewTargetInFunction() {
    test(
        """
        function Foo() {
          const f = async () => {
            return new.target;
          };
        }
        """,
        """
        function Foo() {
          const f = () => {
            const ASYNC_NEW_TARGET$3 = new.target;
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return ASYNC_NEW_TARGET$3;
                });
          };
        }
        """);
  }

  @Test
  public void testNestedArrowFunctionUsingNewTarget() {
    test(
        """
        function Foo() {
          const f = async () => (() => new.target);
        }
        """,
        """
        function Foo() {
          const f = () => {
            const ASYNC_NEW_TARGET$3 = new.target;
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return () => {
                    return ASYNC_NEW_TARGET$3;
                  };
                });
          };
        }
        """);
  }

  @Test
  public void testAsyncFunctionUsingNewTarget() {
    test(
        """
        async function f() {
          return new.target;
        }
        """,
        """
        function f() {
          const ASYNC_NEW_TARGET$1 = new.target;
          return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
              function* () {
                return ASYNC_NEW_TARGET$1;
              });
        }
        """);
  }

  @Test
  public void testAsyncClassMethodWithAsyncArrowUsingNewTarget() {
    test(
        externs(new TestExternsBuilder().addConsole().addJSCompLibraries().build()),
        srcs(
            """
            class A {
              async f() {
                let g = async () => { console.log(new.target); };
                g();
              }
            }
            """),
        expected(
            """
            class A {
              f() {
                const ASYNC_NEW_TARGET$1 = new.target;
                return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                    function* () {
                      let g = () => {
                        return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                            function* () {
                              console.log(ASYNC_NEW_TARGET$1);
                            });
                      };
                      g();
                    });
              }
            }
            """));
  }

  @Test
  public void testNonAsyncClassMethodWithAsyncArrowUsingNewTarget() {
    test(
        externs(new TestExternsBuilder().addConsole().addJSCompLibraries().build()),
        srcs(
            """
            class A {
              f() {
                let g = async () => { console.log(new.target); };
                g();
              }
            }
            """),
        expected(
            """
            class A {
              f() {
                let g = () => {
                  const ASYNC_NEW_TARGET$3 = new.target;
                  return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                      function* () {
                        console.log(ASYNC_NEW_TARGET$3);
                      });
                };
                g();
              }
            }
            """));
  }

  @Test
  public void testDefaultParamArrowUsingThisArgumentsNewTarget() {
    test(
        """
        async function f(a = () => this, b = () => arguments, c = () => new.target) {
          return a();
        }
        """,
        """
        function f(a = () => {
          return this;
        }, b = () => {
          return arguments;
        }, c = () => {
          return new.target;
        }) {
          return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
              function* () {
                return a();
              });
        }
        """);
  }

  @Test
  public void testDefaultParamArrowUsingSuperProp() {
    test(
        """
        class A {
          prop() {
            return 1;
          }
        }
        class B extends A {
          async m(a = () => super.prop()) {
            return a();
          }
        }
        """,
        """
        class A {
          prop() {
            return 1;
          }
        }
        class B extends A {
          m(a = () => {
            return super.prop();
          }) {
            return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(
                function* () {
                  return a();
                });
          }
        }
        """);
  }

  @Test
  public void testDefaultParamAsyncArrowUsingThis() {
    test(
        """
        async function f(a = async () => this) {
          return a();
        }
        """,
        """
        function f(a = () => {
          const ASYNC_THIS$3 = this;
          return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(function*() {
            return ASYNC_THIS$3;
          });
        }) {
          return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(function*() {
            return a();
          });
        }
        """);
  }

  @Test
  public void testDefaultParamArrowInNestedAsyncArrowUsingThis() {
    test(
        """
        async function f() {
          const g = async (a = () => this) => a();
          return g();
        }
        """,
        """
        function f() {
          const ASYNC_THIS$1 = this;
          return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(function*() {
            const g = (a = () => {
              return ASYNC_THIS$1;
            }) => {
              return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(function*() {
                return a();
              });
            };
            return g();
          });
        }
        """);
  }

  @Test
  public void testDefaultParamArrowInNonAsyncFunctionInAsyncFunction() {
    test(
        """
        async function f() {
          function g(a = () => this) {
            return a();
          }
          return g();
        }
        """,
        """
        function f() {
          return (0, $jscomp.asyncExecutePromiseGeneratorFunction)(function*() {
            function g(a = () => {
              return this;
            }) {
              return a();
            }
            return g();
          });
        }
        """);
  }

  @Test
  public void testObjectLiteralAsyncMethodSuperCall() {
    // TODO(b/572972833): Object-literal async method super.m() passes null enclosing class to
    // AstFactory, causing NPE.
    RuntimeException e =
        assertThrows(
            RuntimeException.class,
            () ->
                testSame(
                    """
                    const obj = {
                      async m() {
                        return super.toString();
                      }
                    };
                    """));
    Throwable root = Throwables.getRootCause(e);
    assertThat(root).isInstanceOf(NullPointerException.class);
    assertThat(root).hasMessageThat().contains("Node.isClass()");
  }

  @Test
  public void testProcessPreinitializesTranspilationNamespaceBeforeScriptFeatureGate() {
    // 1. Output lacks ASYNC_FUNCTIONS (ES2015), plain script without async functions ->
    //    transpilation namespace is pre-initialized when rewriteAsyncFunctions runs.
    Compiler compiler = new Compiler();
    CompilerOptions options = new CompilerOptions();
    options.setLanguageIn(LanguageMode.ECMASCRIPT_NEXT);
    options.setLanguageOut(LanguageMode.ECMASCRIPT_2015);
    options.setRuntimeLibraryMode(RuntimeLibraryMode.RECORD_ONLY);
    compiler.init(
        ImmutableList.of(SourceFile.fromCode("externs.js", "")),
        ImmutableList.of(SourceFile.fromCode("plain.js", "var preExistingGlobal = 1;")),
        options);
    compiler.parseInputs();
    compiler.setLifeCycleStage(LifeCycleStage.NORMALIZED);
    Node externsRoot = compiler.getExternsRoot();
    Node jsRoot = compiler.getJsRoot();
    Node script = jsRoot.getFirstChild();

    PassListBuilder passes = new PassListBuilder(options);
    TranspilationPasses.addTranspilationPasses(passes, options);
    assertThat(passes.contains(TranspilationPasses.rewriteAsyncFunctions)).isTrue();
    TranspilationPasses.rewriteAsyncFunctions.create(compiler).process(externsRoot, jsRoot);

    script.addChildToBack(IR.var(IR.name("addedAfterProcess")));
    StaticScope ns = compiler.getTranspilationNamespace();
    assertThat(ns.getOwnSlot("preExistingGlobal")).isNotNull();
    assertThat(ns.getOwnSlot("addedAfterProcess")).isNull();

    // 2. Output already supports ASYNC_FUNCTIONS (ES2017) -> rewriteAsyncFunctions is not scheduled
    //    and transpilation namespace is not pre-initialized.
    Compiler skipCompiler = new Compiler();
    CompilerOptions skipOptions = new CompilerOptions();
    skipOptions.setLanguageIn(LanguageMode.ECMASCRIPT_NEXT);
    skipOptions.setLanguageOut(LanguageMode.ECMASCRIPT_2017);
    skipOptions.setRuntimeLibraryMode(RuntimeLibraryMode.RECORD_ONLY);
    skipCompiler.init(
        ImmutableList.of(SourceFile.fromCode("externs.js", "")),
        ImmutableList.of(SourceFile.fromCode("plain.js", "var preExistingGlobal = 1;")),
        skipOptions);
    skipCompiler.parseInputs();
    skipCompiler.setLifeCycleStage(LifeCycleStage.NORMALIZED);
    Node skipScript = skipCompiler.getJsRoot().getFirstChild();

    PassListBuilder skipPasses = new PassListBuilder(skipOptions);
    TranspilationPasses.addTranspilationPasses(skipPasses, skipOptions);
    assertThat(skipPasses.contains(TranspilationPasses.rewriteAsyncFunctions)).isFalse();

    skipScript.addChildToBack(IR.var(IR.name("addedAfterProcess")));
    StaticScope skipNs = skipCompiler.getTranspilationNamespace();
    assertThat(skipNs.getOwnSlot("preExistingGlobal")).isNotNull();
    assertThat(skipNs.getOwnSlot("addedAfterProcess")).isNotNull();
  }
}
