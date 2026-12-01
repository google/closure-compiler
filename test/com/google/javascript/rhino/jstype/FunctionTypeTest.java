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
}
