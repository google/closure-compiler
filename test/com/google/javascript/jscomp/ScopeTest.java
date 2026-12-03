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

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Tests for the variable storage in {@link AbstractScope}, exercised through {@link Scope}. */
@RunWith(JUnit4.class)
public final class ScopeTest {

  private Scope globalScope;
  private Scope functionScope;

  @Before
  public void setUp() {
    Node function = IR.function(IR.name("f"), IR.paramList(), IR.block());
    Node root = IR.root(IR.script(IR.exprResult(function)));
    globalScope = Scope.createGlobalScope(root);
    functionScope = Scope.createChildScope(globalScope, function);
  }

  @Test
  public void testDeclare_preservesOrderAndLookupsAcrossStorageTiers() {
    // Crosses every storage representation: empty, single var, array, and map.
    List<Var> declared = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      assertVarsInOrder(functionScope, declared);
      declared.add(declare(functionScope, "v" + i));
    }
    assertVarsInOrder(functionScope, declared);
  }

  @Test
  public void testUndeclare_singleVar() {
    Var a = declare(functionScope, "a");

    functionScope.undeclare(a);

    assertVarsInOrder(functionScope, ImmutableList.of());
  }

  @Test
  public void testUndeclare_twoVars_first() {
    Var a = declare(functionScope, "a");
    Var b = declare(functionScope, "b");

    functionScope.undeclare(a);

    assertVarsInOrder(functionScope, ImmutableList.of(b));
  }

  @Test
  public void testUndeclare_twoVars_second() {
    Var a = declare(functionScope, "a");
    Var b = declare(functionScope, "b");

    functionScope.undeclare(b);

    assertVarsInOrder(functionScope, ImmutableList.of(a));
  }

  @Test
  public void testUndeclare_arrayTier_firstMiddleLast() {
    List<Var> vars = declareN(functionScope, 5);

    functionScope.undeclare(vars.remove(0));
    assertVarsInOrder(functionScope, vars);

    functionScope.undeclare(vars.remove(1));
    assertVarsInOrder(functionScope, vars);

    functionScope.undeclare(vars.remove(vars.size() - 1));
    assertVarsInOrder(functionScope, vars);
  }

  @Test
  public void testUndeclare_grownArrayOfLength4_demotesToSingleVar() {
    // 3 vars are stored in an Object[4] with a trailing null.
    List<Var> vars = declareN(functionScope, 3);

    functionScope.undeclare(vars.remove(0));
    assertVarsInOrder(functionScope, vars);
    functionScope.undeclare(vars.remove(1));
    assertVarsInOrder(functionScope, vars);

    // Growing again after the demotion still works.
    vars.add(declare(functionScope, "x"));
    vars.add(declare(functionScope, "y"));
    assertVarsInOrder(functionScope, vars);
  }

  @Test
  public void testUndeclare_grownArrayOfLength8_demotesToSingleVar() {
    // 5 vars are stored in an Object[8] with trailing nulls.
    List<Var> vars = declareN(functionScope, 5);

    while (vars.size() > 1) {
      functionScope.undeclare(vars.remove(vars.size() - 1));
      assertVarsInOrder(functionScope, vars);
    }
  }

  @Test
  public void testUndeclare_mapTier_preservesOrder() {
    List<Var> vars = declareN(functionScope, 12);

    functionScope.undeclare(vars.remove(5));

    assertVarsInOrder(functionScope, vars);
  }

  @Test
  public void testUndeclareAll_thenRedeclare() {
    List<Var> vars = declareN(functionScope, 10);
    for (Var v : vars) {
      functionScope.undeclare(v);
    }
    assertVarsInOrder(functionScope, ImmutableList.of());

    Var a = declare(functionScope, "a");
    assertVarsInOrder(functionScope, ImmutableList.of(a));
  }

  @Test
  public void testUndeclareThenDeclareSameName_movesToEnd() {
    List<Var> vars = declareN(functionScope, 4);

    functionScope.undeclare(vars.remove(1));
    vars.add(declare(functionScope, "v1"));

    assertVarsInOrder(functionScope, vars);
  }

  @Test
  public void testDeclareInternal_replacingExistingName_singleVar_keepsPosition() {
    assertReplacingExistingNameKeepsPosition(/* count= */ 1);
  }

  @Test
  public void testDeclareInternal_replacingExistingName_arrayTier_keepsPosition() {
    assertReplacingExistingNameKeepsPosition(/* count= */ 4);
  }

  @Test
  public void testDeclareInternal_replacingExistingName_mapTier_keepsPosition() {
    assertReplacingExistingNameKeepsPosition(/* count= */ 12);
  }

  @Test
  public void testVarViews_singleVar_areUnmodifiable() {
    assertVarViewsAreUnmodifiable(/* count= */ 1);
  }

  @Test
  public void testVarViews_arrayTier_areUnmodifiable() {
    assertVarViewsAreUnmodifiable(/* count= */ 4);
  }

  @Test
  public void testVarViews_mapTier_areUnmodifiable() {
    assertVarViewsAreUnmodifiable(/* count= */ 12);
  }

  @Test
  public void testUndeclare_nameNotDeclared_singleVar_throws() {
    assertUndeclareOfUndeclaredVarThrows(/* count= */ 1);
  }

  @Test
  public void testUndeclare_nameNotDeclared_arrayTier_throws() {
    assertUndeclareOfUndeclaredVarThrows(/* count= */ 4);
  }

  @Test
  public void testUndeclare_nameNotDeclared_mapTier_throws() {
    assertUndeclareOfUndeclaredVarThrows(/* count= */ 12);
  }

  @Test
  public void testUndeclare_emptyScope_throws() {
    Var notDeclared = newVar(functionScope, "a");

    assertThrows(IllegalStateException.class, () -> functionScope.undeclare(notDeclared));
  }

  @Test
  public void testDeclareInternal_nameMismatch_throws() {
    Var a = newVar(functionScope, "a");

    var thrown =
        assertThrows(IllegalArgumentException.class, () -> functionScope.declareInternal("b", a));

    assertThat(thrown).hasMessageThat().contains("Var name mismatch");
  }

  @Test
  public void testImplicitVars_functionScope() {
    Var arguments = functionScope.getOwnSlot("arguments");
    Var thisVar = functionScope.getOwnSlot("this");
    Var superVar = functionScope.getOwnSlot("super");

    assertThat(arguments).isNotNull();
    assertThat(thisVar).isNotNull();
    assertThat(superVar).isNotNull();
    // Implicit vars are created once and then reused.
    assertThat(functionScope.getOwnSlot("arguments")).isSameInstanceAs(arguments);
    assertThat(functionScope.getOwnSlot("this")).isSameInstanceAs(thisVar);
    assertThat(functionScope.getArgumentsVar()).isSameInstanceAs(arguments);
    // Implicit vars are not part of the declared vars.
    assertThat(functionScope.getVarCount()).isEqualTo(0);
    assertThat(functionScope.getVarIterable()).isEmpty();
  }

  @Test
  public void testImplicitVars_globalScopeHasNone() {
    assertThat(globalScope.getOwnSlot("arguments")).isNull();
    assertThat(globalScope.getOwnSlot("this")).isNull();
    assertThat(globalScope.getOwnSlot("exports")).isNull();
  }

  private void assertUndeclareOfUndeclaredVarThrows(int count) {
    List<Var> vars = declareN(functionScope, count);
    Var notDeclared = newVar(functionScope, "notDeclared");

    assertThrows(IllegalStateException.class, () -> functionScope.undeclare(notDeclared));

    assertVarsInOrder(functionScope, vars);
  }

  /** Checks that removing through getVarIterable() or getAllSymbols() fails in every tier. */
  private void assertVarViewsAreUnmodifiable(int count) {
    List<Var> vars = declareN(functionScope, count);
    for (Iterable<Var> view :
        ImmutableList.of(functionScope.getVarIterable(), functionScope.getAllSymbols())) {
      Iterator<Var> iterator = view.iterator();
      iterator.next();

      assertThrows(UnsupportedOperationException.class, iterator::remove);
    }

    assertVarsInOrder(functionScope, vars);
  }

  private void assertReplacingExistingNameKeepsPosition(int count) {
    List<Var> vars = declareN(functionScope, count);
    int index = count / 2;
    Var replacement = newVar(functionScope, "v" + index);

    functionScope.declareInternal("v" + index, replacement);
    vars.set(index, replacement);

    assertVarsInOrder(functionScope, vars);
  }

  private static Var declare(Scope scope, String name) {
    return scope.declare(name, IR.name(name), /* input= */ null);
  }

  private static List<Var> declareN(Scope scope, int count) {
    List<Var> vars = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      vars.add(declare(scope, "v" + i));
    }
    return vars;
  }

  private static Var newVar(Scope scope, String name) {
    return new Var(
        name,
        IR.name(name),
        scope,
        /* index= */ -1,
        /* input= */ null,
        /* implicitGoogNamespaceDefinition= */ null);
  }

  private static void assertVarsInOrder(Scope scope, List<Var> expected) {
    assertThat(scope.getVarIterable()).containsExactlyElementsIn(expected).inOrder();
    assertThat(scope.getAllSymbols()).containsExactlyElementsIn(expected).inOrder();
    assertThat(scope.getVarCount()).isEqualTo(expected.size());
    for (Var v : expected) {
      assertThat(scope.getOwnSlot(v.getName())).isSameInstanceAs(v);
      assertThat(scope.hasOwnSlot(v.getName())).isTrue();
    }
    assertThat(scope.getOwnSlot("notDeclared")).isNull();
  }
}
