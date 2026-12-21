/*
 *
 * ***** BEGIN LICENSE BLOCK *****
 * Version: MPL 1.1/GPL 2.0
 *
 * The contents of this file are subject to the Mozilla Public License Version
 * 1.1 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 * http://www.mozilla.org/MPL/
 *
 * Software distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
 * for the specific language governing rights and limitations under the
 * License.
 *
 * The Original Code is Rhino code, released
 * May 6, 1999.
 *
 * The Initial Developer of the Original Code is
 * Netscape Communications Corporation.
 * Portions created by the Initial Developer are Copyright (C) 1997-1999
 * the Initial Developer. All Rights Reserved.
 *
 * Contributor(s):
 *   Nick Santos
 *
 * Alternatively, the contents of this file may be used under the terms of
 * the GNU General Public License Version 2 or later (the "GPL"), in which
 * case the provisions of the GPL are applicable instead of those above. If
 * you wish to allow use of your version of this file only under the terms of
 * the GPL and not to allow others to use your version of this file under the
 * MPL, indicate your decision by deleting the provisions above and replacing
 * them with the notice and other provisions required by the GPL. If you do
 * not delete the provisions above, a recipient may use your version of this
 * file under either the MPL or the GPL.
 *
 * ***** END LICENSE BLOCK ***** */

package com.google.javascript.rhino.jstype;

import static com.google.common.truth.Truth.assertThat;
import static com.google.javascript.rhino.testing.TypeSubject.assertType;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Lists;
import com.google.common.testing.EqualsTester;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.Token;
import com.google.javascript.rhino.jstype.NamedType.ResolutionKind;
import com.google.javascript.rhino.testing.Asserts;
import com.google.javascript.rhino.testing.BaseJSTypeTestCase;
import com.google.javascript.rhino.testing.MapBasedScope;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * Tests for FunctionTypes.
 *
 * @author nicksantos@google.com (Nick Santos)
 */
@RunWith(JUnit4.class)
public class FunctionTypeTest extends BaseJSTypeTestCase {
  @Test
  public void testDefaultReturnType() {
    FunctionType f = FunctionType.builder(registry).build();
    assertThat(f.getReturnType()).isEqualTo(UNKNOWN_TYPE);
  }

  @Test
  public void testSupAndInfOfReturnTypes() {
    FunctionType retString =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters())
            .withInferredReturnType(STRING_TYPE)
            .build();
    FunctionType retNumber =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters())
            .withReturnType(NUMBER_TYPE)
            .build();

    assertLeastSupertype(
        "function(): (number|string)", retString, retNumber);
    assertGreatestSubtype(
        "function(): None", retString, retNumber);

    assertThat(retString.isReturnTypeInferred()).isTrue();
    assertThat(retNumber.isReturnTypeInferred()).isFalse();
    assertThat(((FunctionType) retString.getLeastSupertype(retNumber)).isReturnTypeInferred())
        .isTrue();
    assertThat(((FunctionType) retString.getGreatestSubtype(retString)).isReturnTypeInferred())
        .isTrue();
  }

  @Test
  public void testSupAndInfOfReturnTypesWithDifferentParams() {
    FunctionType retString =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(NUMBER_TYPE))
            .withInferredReturnType(STRING_TYPE)
            .build();
    FunctionType retNumber =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters())
            .withReturnType(NUMBER_TYPE)
            .build();

    assertLeastSupertype(
        "Function", retString, retNumber);
    assertGreatestSubtype(
        "function(...*): None", retString, retNumber);
  }

  @Test
  public void testSupAndInfWithDifferentParams() {
    FunctionType retString =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(NUMBER_TYPE))
            .withReturnType(STRING_TYPE)
            .build();
    FunctionType retNumber =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(STRING_TYPE))
            .withReturnType(NUMBER_TYPE)
            .build();

    assertLeastSupertype(
        "Function", retString, retNumber);
    assertGreatestSubtype(
        "function(...*): None", retString, retNumber);
  }

  @Test
  public void testSupAndInfWithDifferentThisTypes() {
    FunctionType retString =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters())
            .withTypeOfThis(OBJECT_TYPE)
            .withReturnType(STRING_TYPE)
            .build();
    FunctionType retNumber =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters())
            .withTypeOfThis(DATE_TYPE)
            .withReturnType(NUMBER_TYPE)
            .build();

    assertLeastSupertype(
        "function(this:Object): (number|string)", retString, retNumber);
    assertGreatestSubtype(
        "function(this:Date): None", retString, retNumber);
  }

  @Test
  public void testSupAndInfWithDifferentThisTypes2() {
    FunctionType retString =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters())
            .withTypeOfThis(ARRAY_TYPE)
            .withReturnType(STRING_TYPE)
            .build();
    FunctionType retNumber =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters())
            .withTypeOfThis(DATE_TYPE)
            .withReturnType(NUMBER_TYPE)
            .build();

    assertLeastSupertype(
        "function(this:(Array|Date)): (number|string)", retString, retNumber);
    assertGreatestSubtype(
        "function(this:NoObject): None", retString, retNumber);
  }

  @Test
  public void testSupAndInfOfReturnTypesWithNumOfParams() {
    FunctionType twoNumbers =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(NUMBER_TYPE, NUMBER_TYPE))
            .withReturnType(BOOLEAN_TYPE)
            .build();
    FunctionType oneNumber =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(NUMBER_TYPE))
            .withReturnType(BOOLEAN_TYPE)
            .build();

    assertLeastSupertype(
        "function(number, number): boolean", twoNumbers, oneNumber);
    assertGreatestSubtype(
        "function(number): boolean", twoNumbers, oneNumber);
  }

  @Test
  public void testSubtypeWithInterfaceThisType() {
    FunctionType iface = this.createInterfaceType("I", ImmutableList.of(), false);
    FunctionType ifaceReturnBoolean =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters())
            .withTypeOfThis(iface.getInstanceType())
            .withReturnType(BOOLEAN_TYPE)
            .build();
    FunctionType objReturnBoolean =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters())
            .withTypeOfThis(OBJECT_TYPE)
            .withReturnType(BOOLEAN_TYPE)
            .build();
    assertThat(objReturnBoolean.isSubtype(ifaceReturnBoolean)).isTrue();
  }

  @Test
  public void testOrdinaryFunctionPrototype() {
    FunctionType oneNumber =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(NUMBER_TYPE))
            .withReturnType(BOOLEAN_TYPE)
            .build();
    assertThat(oneNumber.getOwnPropertyNames()).isEmpty();
  }

  @Test
  public void testCtorWithPrototypeSet() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      FunctionType ctor = registry.createConstructorType("Foo", null, null, null, null, false);
      assertThat(ctor.getInstanceType().isUnknownType()).isFalse();

      Node node = new Node(Token.OBJECTLIT);
      ctor.defineDeclaredProperty("prototype", UNKNOWN_TYPE, node);
      assertThat(ctor.getInstanceType().isUnknownType()).isTrue();

      assertThat(ctor.getOwnPropertyNames()).isEqualTo(ImmutableSet.<String>of("prototype"));
      assertThat(ctor.isPropertyTypeInferred("prototype")).isTrue();
      assertThat(ctor.getPropertyType("prototype").isUnknownType()).isTrue();

      assertThat(ctor.getPropertyNode("prototype")).isEqualTo(node);
    }
  }

  @Test
  public void testCtorWithInstanceInheritance() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      FunctionType fooCtor =
          FunctionType.builder(registry).forConstructor().withName("Foo").build();
      FunctionType barCtor =
          FunctionType.builder(registry).forConstructor().withName("Bar").build();
      barCtor.setPrototypeBasedOn(fooCtor.getInstanceType());
      fooCtor.getPrototype().defineDeclaredProperty("bar", STRING_TYPE, null);

      assertThat(barCtor.getPrototype().getImplicitPrototype())
          .isEqualTo(fooCtor.getInstanceType());
      assertThat(fooCtor.getInstanceType().getSlot("bar").getType()).isEqualTo(STRING_TYPE);
    }
  }

  @Test
  public void testCtorWithClassSideInheritance() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      FunctionType fooCtor =
          FunctionType.builder(registry).forConstructor().withName("Foo").build();
      // NOTE: FunctionType does not look into the node, only at its token.
      Node source = new Node(Token.CLASS);
      FunctionType barCtor =
          FunctionType.builder(registry)
              .withSourceNode(source)
              .forConstructor()
              .withName("Bar")
              .build();
      barCtor.setPrototypeBasedOn(fooCtor.getInstanceType());
      fooCtor.defineDeclaredProperty("foo", NUMBER_TYPE, null);

      assertThat(barCtor.getImplicitPrototype()).isEqualTo(fooCtor);
      assertThat(barCtor.getSlot("foo").getType()).isEqualTo(NUMBER_TYPE);
    }
  }

  @Test
  public void testEqualityOfProxyForCtor() {
    FunctionType fooCtor;
    // Bar points to `typeof Foo`.
    NamedType barType;

    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      StaticTypedScope emptyScope = new MapBasedScope(ImmutableMap.of());
      TemplateType key = registry.createTemplateType("KEY");
      fooCtor =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Foo")
              .withTemplateKeys(key)
              .build();
      barType = registry.createNamedType(emptyScope, "Bar", "", -1, -1);
      registry.declareType(emptyScope, "Bar", fooCtor);
    }

    assertType(fooCtor).isEqualTo(barType);
    assertType(fooCtor).isSubtypeOf(barType);
    assertThat(barType.isFunctionType()).isTrue();
  }

  @Test
  public void testCtorsSpecializedOnTemplateTypes() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      TemplateType key = registry.createTemplateType("KEY");
      FunctionType fooCtor =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Foo")
              .withTemplateKeys(key)
              .withReturnType(key)
              .build();

      TemplateTypeReplacer stringReplacer =
          TemplateTypeReplacer.forInference(registry, ImmutableMap.of(key, STRING_TYPE));
      TemplateTypeReplacer numberReplacer =
          TemplateTypeReplacer.forInference(registry, ImmutableMap.of(key, NUMBER_TYPE));
      JSType fooOfString = fooCtor.visit(stringReplacer).toMaybeFunctionType();
      JSType fooOfNumber = fooCtor.visit(numberReplacer).toMaybeFunctionType();

      new EqualsTester()
          .addEqualityGroup(fooCtor)
          .addEqualityGroup(fooOfString)
          .addEqualityGroup(fooOfNumber)
          .testEquals();
    }
  }

  @Test
  public void testEmptyFunctionTypes() {
    assertThat(LEAST_FUNCTION_TYPE.isEmptyType()).isTrue();
    assertThat(GREATEST_FUNCTION_TYPE.isEmptyType()).isFalse();
  }

  @Test
  public void testInterfacePrototypeChain1() {
    FunctionType iface = this.createInterfaceType("I", ImmutableList.of(), false);
    assertTypeEquals(
        iface.getPrototype(),
        iface.getInstanceType().getImplicitPrototype());
    assertTypeEquals(
        OBJECT_TYPE,
        iface.getPrototype().getImplicitPrototype());
  }

  @Test
  public void testInterfacePrototypeChain2() {
    FunctionType iface = this.createInterfaceType("I", ImmutableList.of(), false);
    iface.getPrototype().defineDeclaredProperty(
        "numberProp", NUMBER_TYPE, null);

    FunctionType subIface = this.createInterfaceType("SubI", ImmutableList.of(), false);
    subIface.setExtendedInterfaces(
        Lists.<ObjectType>newArrayList(iface.getInstanceType()));
    assertTypeEquals(
        subIface.getPrototype(),
        subIface.getInstanceType().getImplicitPrototype());
    assertTypeEquals(
        OBJECT_TYPE,
        subIface.getPrototype().getImplicitPrototype());

    ObjectType subIfaceInst = subIface.getInstanceType();
    assertThat(subIfaceInst.hasProperty("numberProp")).isTrue();
    assertThat(subIfaceInst.isPropertyTypeDeclared("numberProp")).isTrue();
    assertThat(subIfaceInst.isPropertyTypeInferred("numberProp")).isFalse();
  }

  @Test
  public void testInterfacePrototypeChain3() {
    TemplateType templateT = registry.createTemplateType("T");
    FunctionType iface = this.createInterfaceType("I", ImmutableList.of(templateT), false);
    iface.getPrototype().defineDeclaredProperty(
        "genericProp", templateT, null);

    FunctionType subIface = this.createInterfaceType("SubI", ImmutableList.of(), false);
    subIface.setExtendedInterfaces(
        Lists.<ObjectType>newArrayList(iface.getInstanceType()));
    assertTypeEquals(
        subIface.getPrototype(),
        subIface.getInstanceType().getImplicitPrototype());
    assertTypeEquals(
        OBJECT_TYPE,
        subIface.getPrototype().getImplicitPrototype());

    ObjectType subIfaceInst = subIface.getInstanceType();
    assertThat(subIfaceInst.hasProperty("genericProp")).isTrue();
    assertThat(subIfaceInst.isPropertyTypeDeclared("genericProp")).isTrue();
    assertThat(subIfaceInst.isPropertyTypeInferred("genericProp")).isFalse();
    assertThat(subIfaceInst.getPropertyType("genericProp")).isEqualTo(templateT);
  }

  private void assertLeastSupertype(String s, JSType t1, JSType t2) {
    assertThat(t1.getLeastSupertype(t2).toString()).isEqualTo(s);
    assertThat(t2.getLeastSupertype(t1).toString()).isEqualTo(s);
  }

  private void assertGreatestSubtype(String s, JSType t1, JSType t2) {
    assertThat(t1.getGreatestSubtype(t2).toString()).isEqualTo(s);
    assertThat(t2.getGreatestSubtype(t1).toString()).isEqualTo(s);
  }

  @Test
  public void testequals() {
    FunctionType type = FunctionType.builder(registry).build();
    assertThat(type.equals(null)).isFalse();
    assertThat(type.equals(type)).isTrue();
  }

  @Test
  public void testequalsParams() {
    FunctionType oneNum =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(NUMBER_TYPE))
            .build();
    FunctionType optNum =
        FunctionType.builder(registry)
            .withParameters(registry.createOptionalParameters(NUMBER_TYPE))
            .build();
    FunctionType varNum =
        FunctionType.builder(registry)
            .withParameters(registry.createParametersWithVarArgs(NUMBER_TYPE))
            .build();
    Asserts.assertEquivalenceOperations(oneNum, oneNum);
    Asserts.assertEquivalenceOperations(optNum, optNum);
    Asserts.assertEquivalenceOperations(varNum, varNum);
    assertThat(oneNum.equals(optNum)).isFalse();
    assertThat(oneNum.equals(varNum)).isFalse();
    assertThat(optNum.equals(varNum)).isFalse();
  }

  @Test
  public void testIsEquivalentOptAndVarArgs() {
    FunctionType varNum =
        FunctionType.builder(registry)
            .withParameters(registry.createParametersWithVarArgs(NUMBER_TYPE))
            .build();

    FunctionParamBuilder builder = new FunctionParamBuilder(registry);
    builder.addOptionalParams(NUMBER_TYPE);
    builder.addVarArgs(NUMBER_TYPE);
    FunctionType optAndVarNum =
        FunctionType.builder(registry).withParameters(builder.build()).build();

    // We currently do not consider function(T=, ...T) and function(...T)
    // equivalent. This may change.
    assertThat(varNum.equals(optAndVarNum)).isFalse();
    assertThat(optAndVarNum.equals(varNum)).isFalse();
  }

  @Test
  public void testRecursiveFunction() {
    ProxyObjectType loop = new ProxyObjectType(registry, NUMBER_TYPE);
    FunctionType fn =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(loop))
            .withReturnType(loop)
            .build();

    loop.setReferencedType(fn);
    assertThat(fn.toString()).isEqualTo("function(Function): Function");

    Asserts.assertEquivalenceOperations(fn, loop);
  }

  @Test
  public void testBindSignature() {
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(DATE_TYPE)
            .withParameters(registry.createParameters(STRING_TYPE, NUMBER_TYPE))
            .withReturnType(BOOLEAN_TYPE)
            .build();

    assertThat(fn.getPropertyType("bind").toString())
        .isEqualTo(
            "function((Date|null|undefined), string=, number=):" + " function(...?): boolean");
  }

  @Test
  public void testCallSignature1() {
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(DATE_TYPE)
            .withParameters(registry.createParameters(STRING_TYPE, NUMBER_TYPE))
            .withReturnType(BOOLEAN_TYPE)
            .build();

    assertThat(fn.getPropertyType("call").toString())
        .isEqualTo("function((Date|null|undefined), string, number): boolean");
  }

  @Test
  public void testCallSignature2() {
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(DATE_TYPE)
            .withParameters(registry.createParameters())
            .withReturnType(BOOLEAN_TYPE)
            .build();

    assertThat(fn.getPropertyType("call").toString()).isEqualTo("function((Date|null)=): boolean");
  }

  @Test
  public void testCallBindApplySignatures_unknownThisType() {
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(UNKNOWN_TYPE)
            .withParameters(registry.createParameters(STRING_TYPE))
            .withReturnType(BOOLEAN_TYPE)
            .build();

    FunctionType callFn = fn.getPropertyType("call").toMaybeFunctionType();
    FunctionType bindFn = fn.getPropertyType("bind").toMaybeFunctionType();
    FunctionType applyFn = fn.getPropertyType("apply").toMaybeFunctionType();

    JSType callThisParam = callFn.getParameters().get(0).getJSType();
    JSType bindThisParam = bindFn.getParameters().get(0).getJSType();
    JSType applyThisParam = applyFn.getParameters().get(0).getJSType();

    assertThat(callThisParam).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(callThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(bindThisParam).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(bindThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(callFn.toString()).isEqualTo("function(?, string): boolean");
    assertThat(bindFn.toString()).isEqualTo("function(?, string=): function(...?): boolean");

    assertThat(applyThisParam).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(applyThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(applyFn.toString()).isEqualTo("function(?=, (Object|null)=): boolean");
  }

  @Test
  public void testCallBindApplySignatures_unknownThisType_zeroParams() {
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(UNKNOWN_TYPE)
            .withParameters(registry.createParameters())
            .withReturnType(BOOLEAN_TYPE)
            .build();

    FunctionType callFn = fn.getPropertyType("call").toMaybeFunctionType();
    FunctionType bindFn = fn.getPropertyType("bind").toMaybeFunctionType();
    FunctionType applyFn = fn.getPropertyType("apply").toMaybeFunctionType();

    JSType callThisParam = callFn.getParameters().get(0).getJSType();
    JSType bindThisParam = bindFn.getParameters().get(0).getJSType();
    JSType applyThisParam = applyFn.getParameters().get(0).getJSType();

    assertThat(callThisParam).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(callThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(bindThisParam).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(bindThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(callFn.toString()).isEqualTo("function(?=): boolean");
    assertThat(bindFn.toString()).isEqualTo("function(?): function(...?): boolean");

    assertThat(applyThisParam).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(applyThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(applyFn.toString()).isEqualTo("function(?=, (Object|null)=): boolean");
  }

  @Test
  public void testCallBindApplySignatures_checkedUnknownThisType() {
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(CHECKED_UNKNOWN_TYPE)
            .withParameters(registry.createParameters(STRING_TYPE))
            .withReturnType(BOOLEAN_TYPE)
            .build();

    FunctionType callFn = fn.getPropertyType("call").toMaybeFunctionType();
    FunctionType bindFn = fn.getPropertyType("bind").toMaybeFunctionType();
    FunctionType applyFn = fn.getPropertyType("apply").toMaybeFunctionType();

    JSType callThisParam = callFn.getParameters().get(0).getJSType();
    JSType bindThisParam = bindFn.getParameters().get(0).getJSType();
    JSType applyThisParam = applyFn.getParameters().get(0).getJSType();

    assertThat(callThisParam).isSameInstanceAs(CHECKED_UNKNOWN_TYPE);
    assertThat(callThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(bindThisParam).isSameInstanceAs(CHECKED_UNKNOWN_TYPE);
    assertThat(bindThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(callFn.toString()).isEqualTo("function(??, string): boolean");
    assertThat(bindFn.toString()).isEqualTo("function(??, string=): function(...?): boolean");

    assertThat(applyThisParam).isSameInstanceAs(CHECKED_UNKNOWN_TYPE);
    assertThat(applyThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(applyFn.toString()).isEqualTo("function(??=, (Object|null)=): boolean");
  }

  @Test
  public void testCallBindApplySignatures_allThisType() {
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(ALL_TYPE)
            .withParameters(registry.createParameters(STRING_TYPE))
            .withReturnType(BOOLEAN_TYPE)
            .build();

    FunctionType callFn = fn.getPropertyType("call").toMaybeFunctionType();
    FunctionType bindFn = fn.getPropertyType("bind").toMaybeFunctionType();
    FunctionType applyFn = fn.getPropertyType("apply").toMaybeFunctionType();

    JSType callThisParam = callFn.getParameters().get(0).getJSType();
    JSType bindThisParam = bindFn.getParameters().get(0).getJSType();
    JSType applyThisParam = applyFn.getParameters().get(0).getJSType();

    assertThat(callThisParam).isSameInstanceAs(ALL_TYPE);
    assertThat(callThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(bindThisParam).isSameInstanceAs(ALL_TYPE);
    assertThat(bindThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(callFn.toString()).isEqualTo("function(*, string): boolean");
    assertThat(bindFn.toString()).isEqualTo("function(*, string=): function(...?): boolean");

    assertThat(applyThisParam).isSameInstanceAs(ALL_TYPE);
    assertThat(applyThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(applyFn.toString()).isEqualTo("function(*=, (Object|null)=): boolean");
  }

  @Test
  public void testCallBindApplySignatures_noResolvedThisType() {
    NoResolvedType noResolved = new NoResolvedType(registry, "Foo", null);
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(noResolved)
            .withParameters(registry.createParameters(STRING_TYPE))
            .withReturnType(BOOLEAN_TYPE)
            .build();

    FunctionType callFn = fn.getPropertyType("call").toMaybeFunctionType();
    FunctionType bindFn = fn.getPropertyType("bind").toMaybeFunctionType();
    FunctionType applyFn = fn.getPropertyType("apply").toMaybeFunctionType();

    JSType callThisParam = callFn.getParameters().get(0).getJSType();
    JSType bindThisParam = bindFn.getParameters().get(0).getJSType();
    JSType applyThisParam = applyFn.getParameters().get(0).getJSType();

    // NoResolvedType.isEmptyType() is true, so FunctionType.getTypeOfThis() normalizes it to ?.
    assertThat(callThisParam).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(callThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(bindThisParam).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(bindThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(callFn.toString()).isEqualTo("function(?, string): boolean");
    assertThat(bindFn.toString()).isEqualTo("function(?, string=): function(...?): boolean");

    assertThat(applyThisParam).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(applyThisParam.isExplicitlyVoidable()).isFalse();
    assertThat(applyFn.toString()).isEqualTo("function(?=, (Object|null)=): boolean");
  }

  @Test
  public void testTemplatedFunctionDerivedFunctions() {
    TemplateType template = registry.createTemplateType("T");
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(template)
            .withTemplateKeys(template)
            .withReturnType(BOOLEAN_TYPE)
            .build();

    assertThat(fn.getPropertyType("call").getTemplateTypeMap().getTemplateKeys().toString())
        .isEqualTo("[T]");
    assertThat(fn.getPropertyType("apply").getTemplateTypeMap().getTemplateKeys().toString())
        .isEqualTo("[T]");
    assertThat(fn.getPropertyType("bind").getTemplateTypeMap().getTemplateKeys().toString())
        .isEqualTo("[T]");
    assertThat(fn.getBindReturnType(0).getTemplateTypeMap().getTemplateKeys().toString())
        .isEqualTo("[T]");
  }

  @Test
  public void testPrint_ordinaryFunction_withTemplatedThis() {
    FunctionType fn =
        FunctionType.builder(registry)
            .withTypeOfThis(new TemplateType(registry, "T"))
            .withReturnType(BOOLEAN_TYPE)
            .build();
    assertThat(fn.toString()).isEqualTo("function(this:T, ...?): boolean");
  }

  @Test
  public void testPrint_constructorFunction_withoutSource() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      FunctionType fn = FunctionType.builder(registry).forConstructor().withName("Foo").build();
      assertType(fn).toStringIsEqualTo("function(new:Foo, ...?): ?");
    }
  }

  @Test
  public void testPrint_interfaceFunction_withoutSource() {
    FunctionType fn = FunctionType.builder(registry).forInterface().withName("Foo").build();
    assertType(fn).toStringIsEqualTo("function(this:Foo): ?");
  }

  @Test
  public void testPrint_constructorFunction_withSource() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      FunctionType fn =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Foo")
              .withSourceNode(IR.function(IR.name(""), IR.paramList(), IR.block()))
              .build();
      assertType(fn).toStringIsEqualTo("(typeof Foo)");
    }
  }

  @Test
  public void testPrint_interfaceFunction_withSource() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      FunctionType fn =
          FunctionType.builder(registry)
              .forInterface()
              .withName("Foo")
              .withSourceNode(IR.function(IR.name(""), IR.paramList(), IR.block()))
              .build();
      assertType(fn).toStringIsEqualTo("(typeof Foo)");
    }
  }

  @Test
  public void testSetImplementsOnInterface() {
    FunctionType iface = this.createInterfaceType("I", ImmutableList.of(), false);
    FunctionType subIface = this.createInterfaceType("SubI", ImmutableList.of(), false);
    assertThrows(
        Exception.class,
        () -> subIface.setImplementedInterfaces(ImmutableList.of(iface.getInstanceType())));
  }

  private FunctionType createInterfaceType(
      String name, ImmutableList<TemplateType> templateKeys, boolean struct) {
    FunctionType fn =
        FunctionType.builder(registry)
            .forInterface()
            .withName(name)
            .withParameters()
            .withTemplateKeys(templateKeys)
            .build();
    if (struct) {
      fn.setStruct();
    }
    return fn;
  }

  @Test
  public void testFindAndGetPropertyTypeLazilyDefinesCallApplyBind() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);
    FunctionType ctor;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      ctor = FunctionType.builder(reg).withName("MyService").forConstructor().build();
    }

    assertThat(ctor.findPropertyType("apply")).isNull();
    assertThat(ctor.getOwnPropertyNames()).containsNoneOf("apply", "call", "bind");

    JSType callType = ctor.getPropertyType("call");
    assertThat(callType.isFunctionType()).isTrue();
    assertThat(ctor.getOwnPropertyNames()).contains("call");

    ObjectType fnProto = reg.getNativeObjectType(JSTypeNative.FUNCTION_PROTOTYPE);
    JSType fnType = reg.getNativeType(JSTypeNative.FUNCTION_TYPE);
    for (String prop : ImmutableList.of("apply", "call", "bind")) {
      fnProto.defineDeclaredProperty(prop, fnType, null);
    }

    for (String prop : ImmutableList.of("apply", "bind")) {
      JSType propType = ctor.findPropertyType(prop);
      assertThat(propType).isNotNull();
      assertThat(propType.isFunctionType()).isTrue();
      assertThat(ctor.getOwnPropertyNames()).contains(prop);
    }

    FunctionType ctor2;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      ctor2 = FunctionType.builder(reg).withName("ElementCtor").forConstructor().build();
    }
    assertThat(ctor2.hasOwnProperty("apply")).isFalse();
    assertThat(ctor2.getOwnPropertyNames()).doesNotContain("apply");

    JSType rec = new RecordTypeBuilder(reg).addProperty("apply", fnType, null).build();
    assertType(ctor2).isSubtypeOf(rec);
    assertThat(ctor2.hasOwnProperty("apply")).isTrue();
    assertThat(ctor2.getOwnPropertyNames()).contains("apply");
    assertThat(ctor2.getOwnPropertyNames()).containsNoneOf("call", "bind");
  }

  @Test
  public void testArrowResolvePreservesNamedTemplatizedParamForTemplateTypeReplacer() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);
    StaticTypedScope emptyScope = MapBasedScope.emptyScope();

    FunctionType baseCtor;
    TemplateType tplT;
    NamedType fwdServiceId;
    FunctionType subCtor;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      baseCtor = FunctionType.builder(reg).forConstructor().withName("BaseKey").build();
      ObjectType baseInst = baseCtor.getInstanceType();

      tplT = reg.createTemplateType("T");
      fwdServiceId =
          NamedType.builder(reg, "FwdServiceId")
              .setScope(emptyScope)
              .setResolutionKind(NamedType.ResolutionKind.TYPE_NAME)
              .setErrorReportingLocation("patchers.js", 10, 0)
              .setTemplateTypes(ImmutableList.of(tplT))
              .build();

      subCtor =
          FunctionType.builder(reg)
              .forConstructor()
              .withName("SyncKey")
              .withParameters(reg.createParameters(fwdServiceId))
              .withTemplateKeys(ImmutableList.of(tplT))
              .build();
      subCtor.setImplicitPrototype(baseCtor);
      subCtor.setPrototypeBasedOn(baseInst);

      TemplateType tplV = reg.createTemplateType("V");
      FunctionType svcCtor =
          FunctionType.builder(reg)
              .forConstructor()
              .withName("FwdServiceId")
              .withTemplateKeys(ImmutableList.of(tplV))
              .build();
      reg.declareType(null, "FwdServiceId", svcCtor.getInstanceType());
    }

    JSType paramType = subCtor.getParameters().get(0).getJSType();
    assertThat(paramType).isSameInstanceAs(fwdServiceId);
    assertThat(paramType.isNamedType()).isTrue();
    assertThat(fwdServiceId.getReferencedType().isTemplatizedType()).isTrue();

    TemplateTypeMap map =
        reg.getEmptyTemplateTypeMap()
            .copyWithExtension(
                ImmutableList.of(tplT),
                ImmutableList.of(reg.getNativeType(JSTypeNative.STRING_TYPE)));
    TemplateTypeReplacer replacer = TemplateTypeReplacer.forTotalReplacement(reg, map);
    JSType replaced = subCtor.visit(replacer);
    assertThat(replaced).isSameInstanceAs(subCtor);
    assertThat(replaced.toMaybeFunctionType().getImplicitPrototype()).isSameInstanceAs(baseCtor);
  }

  @Test
  public void testSetPrototypeBasedOnAnonymousObjectLiteralUsesObjectDirectly() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);
    FunctionType animCtor;
    FunctionType anim2Ctor;
    FunctionType barCtor;
    FunctionType fooCtor;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      animCtor = reg.createConstructorType("scope.Animation", null, null, null, null, false);
      anim2Ctor = reg.createConstructorType("scope.Animation2", null, null, null, null, false);
      barCtor = reg.createConstructorType("Bar", null, null, null, null, false);
      fooCtor = reg.createConstructorType("Foo", null, null, null, null, false);
    }

    // Anonymous object literal with own properties.
    ObjectType objLit = reg.createAnonymousObjectType(null);
    assertThat(objLit).isInstanceOf(PrototypeObjectType.class);
    assertThat(((PrototypeObjectType) objLit).isAnonymous()).isTrue();
    JSType fnTy = reg.getNativeType(JSTypeNative.FUNCTION_TYPE);
    objLit.defineInferredProperty("_updatePromises", fnTy, null);
    objLit.defineInferredProperty("_arrangeChildren", fnTy, null);

    // Anonymous object literals have no reference name and are not function prototypes, so
    // setPrototypeBasedOn uses them directly instead of wrapping.
    animCtor.setPrototypeBasedOn(objLit);
    ObjectType proto = animCtor.getPrototype();
    assertThat(proto).isSameInstanceAs(objLit);

    // Subsequent getPropertyType("prototype") preserves the object literal and its own properties.
    JSType lookedUpProto = animCtor.getPropertyType("prototype");
    assertThat(lookedUpProto).isSameInstanceAs(objLit);

    // Adding a later property lands on the same prototype object alongside existing own properties.
    ObjectType protoObj = lookedUpProto.toMaybeObjectType();
    assertThat(protoObj).isNotNull();
    protoObj.defineInferredProperty("_register", fnTy, null);
    assertThat(protoObj.getOwnPropertyNames())
        .containsExactly("_arrangeChildren", "_register", "_updatePromises");

    // Also test via defineDeclaredProperty("prototype", objLit) (the F.prototype = {...} path).
    ObjectType objLit2 = reg.createAnonymousObjectType(null);
    objLit2.defineInferredProperty("foo", fnTy, null);
    assertThat(anim2Ctor.defineDeclaredProperty("prototype", objLit2, null)).isTrue();
    JSType lookedUp2 = anim2Ctor.getPropertyType("prototype");
    assertThat(lookedUp2).isSameInstanceAs(objLit2);
    assertThat(lookedUp2.toMaybeObjectType().getOwnPropertyNames()).contains("foo");

    // Contrast: a named instance type (Foo.prototype = new Bar()) must still be wrapped.
    ObjectType barInst = barCtor.getInstanceType();
    fooCtor.setPrototypeBasedOn(barInst);
    ObjectType fooProto = fooCtor.getPrototype();
    assertThat(fooProto).isNotSameInstanceAs(barInst);
    assertThat(fooProto.getImplicitPrototype()).isSameInstanceAs(barInst);
  }

  @Test
  public void testFunctionPrototypeDisplayNameAndChainedPrototypeAmbiguity() {
    Node srcQuadtree = IR.function(IR.name("quadtree"), IR.paramList(), IR.block());
    Node srcTransform = IR.function(IR.name("Transform"), IR.paramList(), IR.block());
    Node srcTransform1 = IR.function(IR.name("transform$1"), IR.paramList(), IR.block());
    Node srcBar = IR.function(IR.name("Bar"), IR.paramList(), IR.block());
    Node srcSub = IR.function(IR.name("Sub"), IR.paramList(), IR.block());

    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);
    JSType fnTy = reg.getNativeType(JSTypeNative.FUNCTION_TYPE);

    FunctionType transformFn;
    FunctionType transform1Ctor;
    FunctionType quadtreeFn;
    FunctionType quadtreeCtor;
    FunctionType barCtor;
    FunctionType subCtor;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      transformFn =
          FunctionType.builder(reg).withName("Transform").withSourceNode(srcTransform).build();
      transform1Ctor =
          reg.createConstructorType("transform$1", srcTransform1, null, null, null, false);
      quadtreeFn = FunctionType.builder(reg).withName("Quadtree").build();
      quadtreeCtor = reg.createConstructorType("quadtree", srcQuadtree, null, null, null, false);
      barCtor = reg.createConstructorType("Bar", srcBar, null, null, null, false);
      subCtor = reg.createConstructorType("Sub", srcSub, null, null, null, false);
    }

    // Case 1: Ordinary function Transform with anonymous object literal prototype
    // (Transform.prototype = { scale: function() {} }), then constructor transform$1 with
    // transform$1.prototype = Transform.prototype.
    ObjectType anonProto = reg.createAnonymousObjectType(null);
    anonProto.defineInferredProperty("scale", fnTy, null);

    assertThat(transformFn.defineDeclaredProperty("prototype", anonProto, null)).isTrue();
    ObjectType transformProto = transformFn.getPropertyType("prototype").toMaybeObjectType();
    assertThat(transformProto).isSameInstanceAs(anonProto);
    assertThat(transformProto.isFunctionPrototypeType()).isTrue();
    assertThat(transformProto.hasReferenceName()).isTrue();
    assertThat(transformProto.getDisplayName()).isEqualTo("Transform.prototype");
    assertThat(transformProto.getReferenceName()).isEqualTo("Transform.prototype");
    assertThat(((PrototypeObjectType) transformProto).isAnonymous()).isTrue();

    // Materialize transform$1's default prototype slot (implicit prototype = Object) before
    // reassigning transform$1.prototype = Transform.prototype.
    FunctionType objectCtor = reg.getNativeFunctionType(JSTypeNative.OBJECT_FUNCTION_TYPE);
    JSType unusedTransform1DefaultProto = transform1Ctor.getPropertyType("prototype");
    assertThat(transform1Ctor.getSuperClassConstructor()).isSameInstanceAs(objectCtor);

    assertThat(transform1Ctor.defineDeclaredProperty("prototype", transformProto, null)).isTrue();
    ObjectType transform1Proto = transform1Ctor.getPropertyType("prototype").toMaybeObjectType();
    assertThat(transform1Proto).isNotSameInstanceAs(transformProto);
    assertThat(transform1Proto.getImplicitPrototype()).isSameInstanceAs(transformProto);
    assertThat(transform1Ctor.getSuperClassConstructor()).isNull();
    assertThat(transform1Ctor.isAmbiguousConstructor()).isTrue();

    // Case 2: Ordinary function Quadtree with standard function prototype, then constructor
    // quadtree with quadtree.prototype = Quadtree.prototype.
    ObjectType quadtreeProto = quadtreeFn.getPropertyType("prototype").toMaybeObjectType();
    assertThat(quadtreeProto.isFunctionPrototypeType()).isTrue();
    assertThat(quadtreeProto.getDisplayName()).isEqualTo("Quadtree.prototype");

    JSType unusedQuadtreeDefaultProto = quadtreeCtor.getPropertyType("prototype");
    assertThat(quadtreeCtor.getSuperClassConstructor()).isSameInstanceAs(objectCtor);

    assertThat(quadtreeCtor.defineDeclaredProperty("prototype", quadtreeProto, null)).isTrue();
    assertThat(quadtreeCtor.getSuperClassConstructor()).isNull();
    assertThat(quadtreeCtor.isAmbiguousConstructor()).isTrue();

    // Case 3: Clearing owner function on an anonymous prototype clears its synthesized name.
    transformProto.setOwnerFunction(null);
    assertThat(transformProto.isFunctionPrototypeType()).isFalse();
    assertThat(transformProto.getReferenceName()).isNull();

    // Contrast: normal Sub.prototype = new Bar() preserves Bar as superclass constructor and stays
    // unambiguous.
    ObjectType barInst = barCtor.getInstanceType();
    JSType unusedSubDefaultProto = subCtor.getPropertyType("prototype");
    assertThat(subCtor.defineDeclaredProperty("prototype", barInst, null)).isTrue();
    assertThat(subCtor.getSuperClassConstructor()).isSameInstanceAs(barCtor);
    assertThat(subCtor.isAmbiguousConstructor()).isFalse();

    // Case 4: Resetting implicit prototype on a function prototype updates constructor lookup.
    PrototypeObjectType subProto = (PrototypeObjectType) subCtor.getPropertyType("prototype");
    assertThat(subProto.getImplicitPrototype().getConstructor()).isSameInstanceAs(barCtor);
    subProto.setImplicitPrototype(quadtreeProto);
    assertThat(subProto.getImplicitPrototype().getConstructor()).isNull();
    subProto.setImplicitPrototype(barInst);
    assertThat(subProto.getImplicitPrototype().getConstructor()).isSameInstanceAs(barCtor);
    subProto.setImplicitPrototype(null);
    assertThat(subProto.getImplicitPrototype()).isNull();
  }

  @Test
  public void testAnonymousConstructorPrototypeAssignmentAfterGetPrototypeSetsNullPrototype() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);
    StaticTypedScope emptyScope = MapBasedScope.emptyScope();

    FunctionType eventCtor;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      eventCtor = FunctionType.builder(reg).forConstructor().withName("Event").build();
    }
    ObjectType eventInst = eventCtor.getInstanceType();
    ObjectType eventProto = eventCtor.getPrototype();

    // Anonymous constructor without a reference name (mirrors function(new:Event)).
    FunctionType shimCtor =
        FunctionType.builder(reg).forConstructor().withTypeOfThis(eventInst).build();

    // 1. Lazy .prototype access before assignment returns an unknown prototype.
    ObjectType initialProto = shimCtor.getPrototype();
    assertThat(initialProto.isUnknownType()).isTrue();

    // 2. Assigning shim.prototype = Event.prototype creates a non-unknown "null.prototype"
    // inheriting from Event.prototype.
    assertThat(shimCtor.defineDeclaredProperty("prototype", eventProto, null)).isTrue();
    ObjectType assignedProto = shimCtor.getPrototype();
    assertThat(assignedProto.isUnknownType()).isFalse();
    assertThat(assignedProto.getReferenceName()).isEqualTo("null.prototype");
    assertThat(assignedProto.isFunctionPrototypeType()).isTrue();
    assertThat(assignedProto.getImplicitPrototype()).isSameInstanceAs(eventProto);

    // 3. Assigning .prototype through a resolved NamedType alias pointing to an anonymous
    // constructor delegates to the underlying FunctionType.
    FunctionType shim2;
    NamedType shim2Alias;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      shim2 = FunctionType.builder(reg).forConstructor().withTypeOfThis(eventInst).build();
      assertThat(shim2.getPrototype().isUnknownType()).isTrue();
      shim2Alias = reg.createNamedType(emptyScope, "ShimCtorAlias", "ext.js", 1, 0);
      assertThat(reg.declareType(null, "ShimCtorAlias", shim2)).isTrue();
    }
    assertThat(shim2Alias.defineDeclaredProperty("prototype", eventProto, null)).isTrue();
    ObjectType assignedProto2 = shim2.getPrototype();
    assertThat(assignedProto2.isUnknownType()).isFalse();
    assertThat(assignedProto2.getReferenceName()).isEqualTo("null.prototype");
    assertThat(assignedProto2.getImplicitPrototype()).isSameInstanceAs(eventProto);
  }

  @Test
  public void testAnonymousConstructorSynthesizedInstanceHasUnknownPrototype() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);
    ObjectType unk = reg.getNativeObjectType(JSTypeNative.UNKNOWN_TYPE);

    // 1. Closed resolver: anonymous constructor with synthesized InstanceObjectType resolves
    // immediately with UNKNOWN_TYPE implicit prototype and materializes its prototype slot.
    FunctionType ctorClosed = FunctionType.builder(reg).forConstructor().build();
    ObjectType instClosed = ctorClosed.getInstanceType();
    assertThat(instClosed.getImplicitPrototype()).isSameInstanceAs(unk);
    assertThat(instClosed.isUnknownType()).isTrue();
    assertThat(ctorClosed.getOwnPropertyNames()).contains("prototype");

    // 2. Open resolver -> close: matches scope resolution behavior.
    FunctionType ctorOpen;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      ctorOpen = FunctionType.builder(reg).forConstructor().build();
    }
    ObjectType instOpen = ctorOpen.getInstanceType();
    assertThat(instOpen.getImplicitPrototype()).isSameInstanceAs(unk);
    assertThat(instOpen.isUnknownType()).isTrue();
    assertThat(ctorOpen.getOwnPropertyNames()).contains("prototype");
  }

  @Test
  public void testReplacingPrototypeDisassociatesOldPrototypeOwner() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);
    FunctionType ctor;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      ctor = FunctionType.builder(reg).forConstructor().withName("DomEvent").build();
    }

    // 1. Default synthesized prototype initially owns DomEvent.prototype.
    ObjectType defaultProto = ctor.getPropertyType("prototype").toMaybeObjectType();
    assertThat(defaultProto.isFunctionPrototypeType()).isTrue();
    assertThat(defaultProto.getOwnerFunction()).isSameInstanceAs(ctor);
    assertThat(defaultProto.getReferenceName()).isEqualTo("DomEvent.prototype");

    // 2. First anonymous object literal becomes DomEvent.prototype, disassociating defaultProto.
    ObjectType anon1 = reg.createAnonymousObjectType(null);
    assertThat(ctor.defineDeclaredProperty("prototype", anon1, null)).isTrue();
    assertThat(defaultProto.isFunctionPrototypeType()).isFalse();
    assertThat(defaultProto.getOwnerFunction()).isNull();
    assertThat(defaultProto.getReferenceName()).isEqualTo("DomEvent.prototype");
    assertThat(anon1.isFunctionPrototypeType()).isTrue();
    assertThat(anon1.getReferenceName()).isEqualTo("DomEvent.prototype");

    // 3. Second anonymous object literal disassociates anon1 and clears its synthesized refName.
    ObjectType anon2 = reg.createAnonymousObjectType(null);
    assertThat(ctor.defineDeclaredProperty("prototype", anon2, null)).isTrue();
    assertThat(anon1.isFunctionPrototypeType()).isFalse();
    assertThat(anon1.getReferenceName()).isNull();
    assertThat(anon2.isFunctionPrototypeType()).isTrue();
    assertThat(anon2.getReferenceName()).isEqualTo("DomEvent.prototype");

    // 4. Named prototype ("Bar") set via setPrototype loses owner when replaced while preserving
    // its explicit class name "Bar".
    ObjectType namedProto = reg.createObjectType("Bar", null);
    assertThat(ctor.setPrototype(namedProto, null)).isTrue();
    assertThat(anon2.isFunctionPrototypeType()).isFalse();
    assertThat(anon2.getReferenceName()).isNull();
    assertThat(namedProto.isFunctionPrototypeType()).isTrue();
    assertThat(namedProto.getReferenceName()).isEqualTo("Bar");

    ObjectType anon3 = reg.createAnonymousObjectType(null);
    assertThat(ctor.defineDeclaredProperty("prototype", anon3, null)).isTrue();
    assertThat(namedProto.isFunctionPrototypeType()).isFalse();
    assertThat(namedProto.getReferenceName()).isEqualTo("Bar");

    // 5. Replacing with UNKNOWN_TYPE disassociates anon3.
    JSType unk = reg.getNativeType(JSTypeNative.UNKNOWN_TYPE);
    assertThat(ctor.defineDeclaredProperty("prototype", unk, null)).isTrue();
    assertThat(anon3.isFunctionPrototypeType()).isFalse();
    assertThat(anon3.getReferenceName()).isNull();
  }

  @Test
  public void testResolveResolvesFunctionImplicitPrototype() {
    Node classNode = new Node(Token.CLASS);
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);
    StaticTypedScope emptyScope = MapBasedScope.emptyScope();

    NamedType fwdHovercard;
    NamedType fwdChartBehavior;
    NamedType fwdPlacer;
    FunctionType hovercardCtor;
    FunctionType qmarkCtor;
    FunctionType subFn;
    ObjectType hovercardInst;
    ObjectType cbInst;
    ObjectType placerInst;
    ObjectType superBaseInst;
    JSType setPlacerRet;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      // 1. Forward reference to Hovercard queued before Hovercard itself.
      fwdHovercard = reg.createNamedType(emptyScope, "Hovercard", "builder.js", 1, 0);

      // 2. ES6 class Hovercard implementing ChartBehavior, with
      // Hovercard.prototype.constructor = qmarkCtor (whose implicitPrototype is Hovercard ctor)
      // and Hovercard.prototype.setPlacer(): (null|!Hovercard|!HovercardPlacer).
      fwdChartBehavior = reg.createNamedType(emptyScope, "ChartBehavior", "hovercard.js", 1, 0);
      fwdPlacer = reg.createNamedType(emptyScope, "HovercardPlacer", "hovercard.js", 2, 0);

      hovercardCtor =
          FunctionType.builder(reg)
              .forConstructor()
              .withName("Hovercard")
              .withSourceNode(classNode)
              .build();
      hovercardInst = hovercardCtor.getInstanceType();
      reg.declareType(null, "Hovercard", hovercardInst);
      hovercardCtor.setImplementedInterfaces(ImmutableList.of(fwdChartBehavior));

      qmarkCtor = hovercardCtor.forgetParameterAndReturnTypes();
      ObjectType hovercardProto = hovercardCtor.getPrototype();
      assertThat(hovercardProto.defineDeclaredProperty("constructor", qmarkCtor, null)).isTrue();

      JSType nullType = reg.getNativeType(JSTypeNative.NULL_TYPE);
      setPlacerRet =
          UnionType.builder(reg)
              .addAlternate(nullType)
              .addAlternate(hovercardInst)
              .addAlternate(fwdPlacer)
              .build();
      FunctionType setPlacerFn = FunctionType.builder(reg).withReturnType(setPlacerRet).build();
      assertThat(hovercardProto.defineDeclaredProperty("setPlacer", setPlacerFn, null)).isTrue();

      // 3. FunctionType with an unresolved NamedType implicitPrototype resolves to the target type.
      NamedType fwdSuperBase = reg.createNamedType(emptyScope, "SuperBase", "sub.js", 1, 0);
      subFn = FunctionType.builder(reg).withName("subFn").build();
      subFn.setImplicitPrototype(fwdSuperBase);
      assertThat(subFn.getImplicitPrototype()).isSameInstanceAs(fwdSuperBase);
      assertThat(fwdSuperBase.isResolved()).isFalse();

      // 4. ChartBehavior, HovercardPlacer, and SuperBase declared after forward references.
      FunctionType cbCtor =
          FunctionType.builder(reg).forInterface().withName("ChartBehavior").build();
      cbInst = cbCtor.getInstanceType();
      reg.declareType(null, "ChartBehavior", cbInst);

      FunctionType placerCtor =
          FunctionType.builder(reg).forInterface().withName("HovercardPlacer").build();
      placerInst = placerCtor.getInstanceType();
      reg.declareType(null, "HovercardPlacer", placerInst);

      FunctionType superBaseCtor =
          FunctionType.builder(reg).forConstructor().withName("SuperBase").build();
      superBaseInst = superBaseCtor.getInstanceType();
      reg.declareType(null, "SuperBase", superBaseInst);
    }

    assertThat(subFn.resolve(errorReporter)).isSameInstanceAs(subFn);
    assertThat(subFn.getImplicitPrototype()).isSameInstanceAs(superBaseInst);
    assertThat(qmarkCtor.getImplicitPrototype()).isSameInstanceAs(hovercardCtor);
    assertThat(fwdHovercard.resolve(errorReporter)).isSameInstanceAs(hovercardInst);
    assertThat(fwdChartBehavior.resolve(errorReporter)).isSameInstanceAs(cbInst);
    assertThat(hovercardCtor.getImplementedInterfaces()).containsExactly(cbInst);

    JSType resolvedRet = setPlacerRet.resolve(errorReporter);
    assertThat(resolvedRet.isUnionType()).isTrue();
    ImmutableList<JSType> alts = resolvedRet.toMaybeUnionType().getAlternates();
    JSType nullType = reg.getNativeType(JSTypeNative.NULL_TYPE);
    assertThat(alts).hasSize(3);
    assertThat(alts).containsExactly(nullType, hovercardInst, fwdPlacer);
    assertThat(fwdPlacer.resolve(errorReporter)).isSameInstanceAs(placerInst);
  }

  @Test
  public void testResolveInterfaceListsUnwrapNamedTypesAndWarnActualNonObjectTypes() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);
    StaticTypedScope emptyScope = MapBasedScope.emptyScope();

    FunctionType implCtor;
    FunctionType subIface;
    FunctionType onlyBadCtor;
    ObjectType goodIfaceInst;
    NamedType strNt;
    ImmutableList<ObjectType> onlyBadImpls;

    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      NamedType goodNt =
          NamedType.builder(reg, "GoodIface")
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setScope(emptyScope)
              .setErrorReportingLocation("impl.js", 1, 0)
              .build();
      strNt =
          NamedType.builder(reg, "StrAlias")
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setScope(emptyScope)
              .setErrorReportingLocation("impl.js", 2, 0)
              .build();
      NamedType symNt =
          NamedType.builder(reg, "SymAlias")
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setScope(emptyScope)
              .setErrorReportingLocation("impl.js", 3, 0)
              .build();
      NamedType unionNt =
          NamedType.builder(reg, "NumOrStr")
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setScope(emptyScope)
              .setErrorReportingLocation("sub.js", 4, 0)
              .build();
      NamedType unresolvedNt =
          NamedType.builder(reg, "MissingIface")
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setScope(emptyScope)
              .setErrorReportingLocation("impl.js", 5, 0)
              .build();

      implCtor =
          FunctionType.builder(reg)
              .withName("ImplCtor")
              .withSourceNode(IR.function(IR.name("ImplCtor"), IR.paramList(), IR.block()))
              .forConstructor()
              .build();
      implCtor.setImplementedInterfaces(ImmutableList.of(goodNt, strNt, symNt, unresolvedNt));

      subIface =
          FunctionType.builder(reg)
              .withName("SubIface")
              .withSourceNode(IR.function(IR.name("SubIface"), IR.paramList(), IR.block()))
              .forInterface()
              .build();
      subIface.setExtendedInterfaces(ImmutableList.of(goodNt, unionNt));

      // Constructor implementing ONLY a non-object NamedType: resolveTypeListHelper emits the
      // warning and continues without setting `changed = true`, keeping the original list.
      onlyBadCtor =
          FunctionType.builder(reg)
              .withName("OnlyBadCtor")
              .withSourceNode(IR.function(IR.name("OnlyBadCtor"), IR.paramList(), IR.block()))
              .forConstructor()
              .build();
      onlyBadImpls = ImmutableList.of(strNt);
      onlyBadCtor.setImplementedInterfaces(onlyBadImpls);

      // Declare target types after forward NamedType references.
      goodIfaceInst =
          FunctionType.builder(reg).withName("GoodIface").forInterface().build().getInstanceType();
      reg.declareType(null, "GoodIface", goodIfaceInst);
      reg.declareType(null, "StrAlias", reg.getNativeType(JSTypeNative.STRING_TYPE));
      reg.declareType(null, "SymAlias", reg.getNativeType(JSTypeNative.SYMBOL_TYPE));
      reg.declareType(null, "NumOrStr", reg.getNativeType(JSTypeNative.NUMBER_STRING));
    }

    ImmutableList<ObjectType> impls = implCtor.getOwnImplementedInterfaces();
    assertThat(impls).hasSize(2);
    assertThat(impls.get(0)).isSameInstanceAs(goodIfaceInst);
    assertThat(impls.get(1)).isSameInstanceAs(reg.getNativeObjectType(JSTypeNative.UNKNOWN_TYPE));

    ImmutableList<ObjectType> extended = subIface.getExtendedInterfaces();
    assertThat(extended).hasSize(1);
    assertThat(extended.get(0)).isSameInstanceAs(goodIfaceInst);

    ImmutableList<ObjectType> preservedOnlyBadImpls = onlyBadCtor.getOwnImplementedInterfaces();
    assertThat(preservedOnlyBadImpls).isSameInstanceAs(onlyBadImpls);
    assertThat(preservedOnlyBadImpls).hasSize(1);
    assertThat(preservedOnlyBadImpls.get(0)).isSameInstanceAs(strNt);

    errorReporter.expectAllWarnings(
        "Bad type annotation. Unknown type MissingIface",
        "not an object type: string (at " + implCtor + ")",
        "not an object type: symbol (at " + implCtor + ")",
        "not an object type: (number|string) (at " + subIface + ")",
        "not an object type: string (at " + onlyBadCtor + ")");
    errorReporter.verifyHasEncounteredAllWarningsAndErrors();
  }

  @Test
  public void testCallBindApplyNonNativeUnknownThisType() {
    ObjectType anonInst;
    FunctionType anonThisFn;
    ObjectType protoUnkInst;
    FunctionType protoUnkThisFn;

    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      FunctionType anonCtor = FunctionType.builder(registry).forConstructor().build();
      anonInst = anonCtor.getInstanceType();
      anonThisFn =
          FunctionType.builder(registry)
              .withTypeOfThis(anonInst)
              .withParameters(registry.createParameters(NUMBER_TYPE))
              .withReturnType(STRING_TYPE)
              .build();

      FunctionType protoUnkCtor =
          FunctionType.builder(registry).withName("ProtoUnkSub").forConstructor().build();
      ((PrototypeObjectType) protoUnkCtor.getPrototype())
          .setImplicitPrototype(registry.getNativeObjectType(JSTypeNative.UNKNOWN_TYPE));
      protoUnkInst = protoUnkCtor.getInstanceType();
      protoUnkThisFn =
          FunctionType.builder(registry)
              .withTypeOfThis(protoUnkInst)
              .withParameters(registry.createParameters(NUMBER_TYPE))
              .withReturnType(STRING_TYPE)
              .build();
    }

    // Non-native unknown ObjectTypes (anonymous ctor instance, prototype-unknown subclass):
    // `call`, `bind`, and `apply` all wrap `this` in `(Sub|null|undefined)`.
    assertCallBindApplyThisParam(anonThisFn, anonInst);
    assertCallBindApplyThisParam(protoUnkThisFn, protoUnkInst);
  }

  private void assertCallBindApplyThisParam(FunctionType fn, ObjectType expectedThis) {
    assertThat(expectedThis.isUnknownType()).isTrue();
    for (String prop : ImmutableList.of("call", "bind", "apply")) {
      FunctionType propFn = fn.getPropertyType(prop).toMaybeFunctionType();
      assertType(propFn.getParameters().get(0).getJSType())
          .isUnionOf(expectedThis, NULL_TYPE, VOID_TYPE);
    }
  }

  @Test
  public void testGreatestSubtypeUnionReturnTypes() {
    JSType retBs = createUnionType(BOOLEAN_TYPE, STRING_TYPE);
    JSType retSn = createUnionType(STRING_TYPE, NUMBER_TYPE);
    FunctionType fnRetBs =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(BOOLEAN_TYPE))
            .withReturnType(retBs)
            .build();
    FunctionType fnRetSn =
        FunctionType.builder(registry)
            .withParameters(registry.createParameters(BOOLEAN_TYPE))
            .withReturnType(retSn)
            .build();
    assertGreatestSubtype("function(boolean): string", fnRetBs, fnRetSn);
  }

  @Test
  public void testLeastFunctionTypeFindPropertyTypeReturnsNoTypeForMissingProperties() {
    Property.Key symKey =
        new Property.SymbolKey(new KnownSymbolType(registry, "Symbol.forTesting"));

    assertType(LEAST_FUNCTION_TYPE.findPropertyType("missing")).isEqualTo(NO_TYPE);
    assertType(LEAST_FUNCTION_TYPE.findPropertyType(symKey)).isEqualTo(NO_TYPE);
    assertThat(GREATEST_FUNCTION_TYPE.findPropertyType("missing")).isNull();
    assertThat(GREATEST_FUNCTION_TYPE.findPropertyType(symKey)).isNull();
  }
}
