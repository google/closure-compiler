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
 *   John Lenz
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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.javascript.rhino.JSDocInfo;
import com.google.javascript.rhino.testing.BaseJSTypeTestCase;
import com.google.javascript.rhino.testing.MapBasedScope;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class TemplatizedTypeTest extends BaseJSTypeTestCase {

  /** Tests the behavior of variants type. */
  @Test
  public void testTemplatizedType() {
    TemplatizedType arrOfString = createTemplatizedType(
        ARRAY_TYPE, STRING_TYPE);
    assertTypeCanAssignToItself(arrOfString);
    assertThat(arrOfString.isSubtype(ARRAY_TYPE)).isTrue();
    assertThat(ARRAY_TYPE.isSubtypeOf(arrOfString)).isTrue();

    TemplatizedType arrOfNumber = createTemplatizedType(
        ARRAY_TYPE, NUMBER_TYPE);
    assertTypeCanAssignToItself(arrOfNumber);
    assertThat(arrOfNumber.isSubtype(ARRAY_TYPE)).isTrue();
    assertThat(ARRAY_TYPE.isSubtypeOf(arrOfNumber)).isTrue();

    assertThat(arrOfString.equals(createTemplatizedType(ARRAY_TYPE, STRING_TYPE))).isTrue();

    assertThat(arrOfString.equals(ARRAY_TYPE)).isFalse();
    assertThat(arrOfString.equals(ARRAY_TYPE)).isFalse();
    assertThat(arrOfString.equals(arrOfNumber)).isFalse();
    assertThat(arrOfNumber.equals(arrOfString)).isFalse();
  }

  @Test
  public void testPrint1() {
    TemplatizedType arrOfString = createTemplatizedType(
        ARRAY_TYPE, STRING_TYPE);
    assertThat(arrOfString.toString()).isEqualTo("Array<string>");
  }

  @Test
  public void testPrint2() {
    TemplatizedType arrOfTemplateType = createTemplatizedType(
        ARRAY_TYPE, new TemplateType(registry, "T"));
    assertThat(arrOfTemplateType.toString()).isEqualTo("Array<T>");
  }

  @Test
  public void testPrint3() {
    TemplatizedType arrOfUnknown = createTemplatizedType(
        ARRAY_TYPE, UNKNOWN_TYPE);
    assertThat(arrOfUnknown.toString()).isEqualTo("Array<?>");
  }

  @Test
  public void testPrintingRawType() {
    ObjectType rawType = createCustomTemplatizedType("Foo");

    assertThat(rawType.toString()).isEqualTo("Foo");
  }

  @Test
  public void testDifferentRawTypes() {
    TemplatizedType arrOfNumber = createTemplatizedType(
        ARRAY_TYPE, NUMBER_TYPE);
    TemplatizedType objType = createTemplatizedType(
        OBJECT_TYPE, UNKNOWN_TYPE);
    assertThat(arrOfNumber.isSubtype(objType)).isTrue();
    assertThat(objType.isSubtype(arrOfNumber)).isFalse();
  }

  @Test
  public void testSubtypingAndEquivalenceAmongCustomTemplatizedTypes() {
    ObjectType rawType = createCustomTemplatizedType("Baz");

    JSType templatizedStringNumber =
        registry.createTemplatizedType(rawType, ImmutableList.of(STRING_TYPE, NUMBER_TYPE));
    JSType secondTemplatizedStringNumber =
        registry.createTemplatizedType(rawType, ImmutableList.of(STRING_TYPE, NUMBER_TYPE));
    JSType templatizedStringAll =
        registry.createTemplatizedType(rawType, ImmutableList.of(STRING_TYPE, ALL_TYPE));
    JSType templatizedStringUnknown =
        registry.createTemplatizedType(rawType, ImmutableList.of(STRING_TYPE, UNKNOWN_TYPE));
    JSType templatizedUnknownUnknown =
        registry.createTemplatizedType(rawType, ImmutableList.of(UNKNOWN_TYPE, UNKNOWN_TYPE));

    assertType(templatizedStringNumber).isSubtypeOf(rawType);
    assertType(templatizedStringAll).isSubtypeOf(rawType);
    assertType(templatizedStringUnknown).isSubtypeOf(rawType);
    assertType(templatizedUnknownUnknown).isSubtypeOf(rawType);

    assertType(templatizedStringNumber).isNotEqualTo(rawType);
    assertType(templatizedStringAll).isNotEqualTo(rawType);
    assertType(templatizedStringUnknown).isNotEqualTo(rawType);

    assertType(templatizedStringNumber).isEqualTo(secondTemplatizedStringNumber);
    // TODO(b/110224889): This case should probably be `assertTypeNotEquals`.
    assertType(templatizedUnknownUnknown).isEqualTo(rawType);

    assertType(rawType).isSubtypeOf(templatizedStringNumber);
    assertType(rawType).isSubtypeOf(templatizedStringAll);
    assertType(rawType).isSubtypeOf(templatizedStringUnknown);
    assertType(rawType).isSubtypeOf(templatizedUnknownUnknown);

    assertType(templatizedStringNumber).isSubtypeOf(secondTemplatizedStringNumber);
    assertType(templatizedStringNumber).isNotSubtypeOf(templatizedStringAll);
    assertType(templatizedStringAll).isNotSubtypeOf(templatizedStringNumber);

    assertType(templatizedStringAll).isSubtypeOf(templatizedStringUnknown);
    assertType(templatizedStringUnknown).isSubtypeOf(templatizedStringAll);
  }

  @Test
  public void testEqualityWithRawType_whenSpecializedOnUnknown_includingHashcode() {
    ObjectType rawType = createCustomTemplatizedType("Baz");

    JSType templatizedUnknownString =
        registry.createTemplatizedType(rawType, ImmutableList.of(UNKNOWN_TYPE, STRING_TYPE));
    assertType(rawType).isNotEqualTo(templatizedUnknownString);

    JSType templatizedStringUnknown =
        registry.createTemplatizedType(rawType, ImmutableList.of(STRING_TYPE, UNKNOWN_TYPE));
    assertType(rawType).isNotEqualTo(templatizedStringUnknown);

    JSType templatizedUnknownUnknown =
        registry.createTemplatizedType(rawType, ImmutableList.of(UNKNOWN_TYPE, UNKNOWN_TYPE));
    assertType(rawType).isEqualTo(templatizedUnknownUnknown);

    JSType templatizedCheckedUnknownUnknown =
        registry.createTemplatizedType(
            rawType, ImmutableList.of(CHECKED_UNKNOWN_TYPE, UNKNOWN_TYPE));
    assertType(rawType).isNotEqualTo(templatizedCheckedUnknownUnknown);

    TemplateType ramdomTemplate = this.registry.createTemplateType("X");
    JSType templatizedTemplateUnknown =
        registry.createTemplatizedType(rawType, ImmutableList.of(ramdomTemplate, UNKNOWN_TYPE));
    assertType(ramdomTemplate).isUnknown();
    assertType(rawType).isNotEqualTo(templatizedTemplateUnknown);

    final NamedType resolvedNamedUnknown;
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      resolvedNamedUnknown = this.registry.createNamedType(null, "Y", "", -1, -1);
      resolvedNamedUnknown.setReferencedType(UNKNOWN_TYPE);
    }
    JSType templatizedResolvedNamedUnknownUnknown =
        registry.createTemplatizedType(
            rawType, ImmutableList.of(resolvedNamedUnknown, UNKNOWN_TYPE));
    assertType(resolvedNamedUnknown).isUnknown();
    assertType(rawType).isEqualTo(templatizedResolvedNamedUnknownUnknown);

    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      NamedType unresolvedNamedUnknown = this.registry.createNamedType(null, "Y", "", -1, -1);
      unresolvedNamedUnknown.setReferencedType(UNKNOWN_TYPE);

      JSType templatizedUnresolvedNamedUnknownUnknown =
          registry.createTemplatizedType(
              rawType, ImmutableList.of(unresolvedNamedUnknown, UNKNOWN_TYPE));
      assertType(resolvedNamedUnknown).isUnknown();
      // Not equal because we don't know yet whether the type args are all unknown.
      assertType(rawType).isNotEqualTo(templatizedUnresolvedNamedUnknownUnknown);
    }
  }

  @Test
  public void testGetPropertyTypeOnTemplatizedType() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      TemplateType templateT = registry.createTemplateType("T");
      FunctionType ctor = // function<T>(new:Foo<T>)
          registry.createConstructorType(
              "Foo", null, null, null, ImmutableList.of(templateT), false);
      ObjectType rawType = ctor.getInstanceType(); // Foo<T> == Foo
      rawType.defineDeclaredProperty("property", templateT, null);

      JSType templatizedNumber = registry.createTemplatizedType(rawType, NUMBER_TYPE);
      assertType(templatizedNumber.toObjectType().getPropertyType("property"))
          .isEqualTo(NUMBER_TYPE);
    }
  }

  @Test
  public void testFindPropertyTypeOnTemplatizedType() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      TemplateType templateT = registry.createTemplateType("T");
      FunctionType ctor = // function<T>(new:Foo<T>)
          registry.createConstructorType(
              "Foo", null, null, null, ImmutableList.of(templateT), false);
      ObjectType rawType = ctor.getInstanceType(); // Foo<T> == Foo
      rawType.defineDeclaredProperty("property", templateT, null);

      JSType templatizedNumber = registry.createTemplatizedType(rawType, NUMBER_TYPE);
      assertType(templatizedNumber.findPropertyType("property")).isEqualTo(NUMBER_TYPE);
    }
  }

  @Test
  public void testGreatestSubtypeWithSubclass() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      TemplateType templateT = registry.createTemplateType("T");

      FunctionType baseCtor = registry.createConstructorType(
          "Base", null, null, null, ImmutableList.of(templateT), false);
      ObjectType baseRaw = baseCtor.getInstanceType();

      FunctionType subCtor = registry.createConstructorType(
          "Sub", null, null, null, ImmutableList.of(templateT), false);
      subCtor.setPrototypeBasedOn(baseRaw);
      ObjectType subRaw = subCtor.getInstanceType();

      JSType baseNumber = registry.createTemplatizedType(baseRaw, NUMBER_TYPE);
      JSType subNumber = registry.createTemplatizedType(subRaw, NUMBER_TYPE);

      assertType(baseNumber.getGreatestSubtype(subNumber)).isEqualTo(subNumber);
      assertType(subNumber.getGreatestSubtype(baseNumber)).isEqualTo(subNumber);
    }
  }

  @Test
  public void testGreatestSubtypeWithIncompatibleGenerics() {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      TemplateType templateT = registry.createTemplateType("T");

      FunctionType baseCtor = registry.createConstructorType(
          "Base", null, null, null, ImmutableList.of(templateT), false);
      ObjectType baseRaw = baseCtor.getInstanceType();

      FunctionType subCtor = registry.createConstructorType(
          "Sub", null, null, null, ImmutableList.of(templateT), false);
      subCtor.setPrototypeBasedOn(baseRaw);
      ObjectType subRaw = subCtor.getInstanceType();

      JSType baseNumber = registry.createTemplatizedType(baseRaw, NUMBER_TYPE);
      JSType subString = registry.createTemplatizedType(subRaw, STRING_TYPE);

      assertType(baseNumber.getGreatestSubtype(subString)).isEqualTo(NO_OBJECT_TYPE);
      assertType(subString.getGreatestSubtype(baseNumber)).isEqualTo(NO_OBJECT_TYPE);
    }
  }

  /** Returns an unspecialized type with the provided name and two type parameters. */
  private ObjectType createCustomTemplatizedType(String rawName) {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      FunctionType ctor = // function<T,U>(new:Foo<T,U>)
          registry.createConstructorType(
              rawName,
              null,
              null,
              null,
              ImmutableList.of(registry.createTemplateType("T"), registry.createTemplateType("U")),
              false);
      return ctor.getInstanceType(); // Foo<T, U> == Foo
    }
  }

  /** Assert that a type can assign to itself. */
  private void assertTypeCanAssignToItself(JSType type) {
    assertThat(type.isSubtypeOf(type)).isTrue();
  }

  @Test
  public void testResolveRebuildsDistinctSlotAndPreservesOriginalTemplateArgs() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter, ImmutableSet.of("MissingKey"));
    JSType strType = reg.getNativeType(JSTypeNative.STRING_TYPE);
    JSType numType = reg.getNativeType(JSTypeNative.NUMBER_TYPE);
    ObjectType rawObj;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      rawObj =
          reg.createConstructorType(
                  "Dict",
                  null,
                  null,
                  null,
                  ImmutableList.of(reg.createTemplateType("T"), reg.createTemplateType("U")),
                  false)
              .getInstanceType();
    }
    StaticTypedScope emptyScope = MapBasedScope.emptyScope();

    JSType missing;
    JSType alias;
    TemplatizedType rebuildOrig;
    TemplatizedType unchangedOrig;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      missing = reg.createNamedType(emptyScope, "MissingKey", "a.js", 1, 0);
      alias = reg.createNamedType(emptyScope, "NumAlias", "a.js", 2, 0);
      rebuildOrig = reg.createTemplatizedType(rawObj, ImmutableList.of(missing, alias));
      unchangedOrig = reg.createTemplatizedType(rawObj, ImmutableList.of(strType, numType));
      reg.declareType(null, "NumAlias", numType);
    }

    assertThat(unchangedOrig.resolve(errorReporter)).isSameInstanceAs(unchangedOrig);

    JSType rebuilt = rebuildOrig.resolve(errorReporter);
    assertThat(rebuilt).isNotSameInstanceAs(rebuildOrig);
    assertThat(rebuildOrig.getTemplateTypes()).hasSize(2);
    assertThat(rebuildOrig.getTemplateTypes().get(0)).isSameInstanceAs(missing);
    assertThat(rebuildOrig.getTemplateTypes().get(1)).isSameInstanceAs(alias);

    ImmutableList<JSType> rebuiltArgs = rebuilt.toMaybeTemplatizedType().getTemplateTypes();
    assertThat(rebuiltArgs).hasSize(2);
    assertThat(rebuiltArgs.get(0)).isNotSameInstanceAs(missing);
    assertThat(rebuiltArgs.get(0).isNoResolvedType()).isTrue();
    assertThat(rebuiltArgs.get(0).toString()).isEqualTo("NoResolvedType<MissingKey>");
    assertType(rebuiltArgs.get(1)).isEqualTo(numType);
  }

  @Test
  public void testResolveFollowsChainedTypedefToNoResolvedWithTemplateArgs() {
    JSTypeRegistry reg =
        new JSTypeRegistry(errorReporter, ImmutableSet.of("MissingKey", "MissingPromise"));
    JSType strType = reg.getNativeType(JSTypeNative.STRING_TYPE);
    ObjectType arrType = reg.getNativeObjectType(JSTypeNative.ARRAY_TYPE);
    ObjectType rawObj;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      rawObj =
          reg.createConstructorType(
                  "Dict",
                  null,
                  null,
                  null,
                  ImmutableList.of(reg.createTemplateType("T"), reg.createTemplateType("U")),
                  false)
              .getInstanceType();
    }
    StaticTypedScope emptyScope = MapBasedScope.emptyScope();

    TemplatizedType origDict;
    JSType arrElem;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      JSType elemAlias = reg.createNamedType(emptyScope, "ElemType", "a.js", 1, 0);
      arrElem = reg.createTemplatizedType(arrType, ImmutableList.of(elemAlias));
      NamedType missingPromise =
          NamedType.builder(reg, "MissingPromise")
              .setScope(emptyScope)
              .setResolutionKind(NamedType.ResolutionKind.TYPE_NAME)
              .setErrorReportingLocation("a.js", 2, 0)
              .setTemplateTypes(ImmutableList.of(arrElem))
              .build();
      reg.declareType(null, "ChildrenReference", missingPromise);

      JSType missingKey = reg.createNamedType(emptyScope, "MissingKey", "a.js", 3, 0);
      JSType refAlias = reg.createNamedType(emptyScope, "ChildrenReference", "a.js", 4, 0);
      origDict = reg.createTemplatizedType(rawObj, ImmutableList.of(missingKey, refAlias));
      reg.declareType(null, "ElemType", strType);
    }

    JSType expectedArrStr = arrElem.resolve(errorReporter);
    JSType rebuilt = origDict.resolve(errorReporter);
    assertThat(rebuilt).isNotSameInstanceAs(origDict);
    ImmutableList<JSType> rebuiltArgs = rebuilt.toMaybeTemplatizedType().getTemplateTypes();
    assertThat(rebuiltArgs).hasSize(2);
    assertThat(rebuiltArgs.get(0).toString()).isEqualTo("NoResolvedType<MissingKey>");
    assertThat(rebuiltArgs.get(1).toString()).isEqualTo("NoResolvedType<MissingPromise>");
    NoResolvedType noResolved = (NoResolvedType) rebuiltArgs.get(1);
    assertThat(noResolved.getReferenceName()).isEqualTo("MissingPromise");
    assertThat(noResolved.getTemplateTypes()).containsExactly(expectedArrStr);
    assertThat(expectedArrStr.toMaybeTemplatizedType().getTemplateTypes()).containsExactly(strType);
  }

  @Test
  public void testResolvePreservesCyclicMidResolutionNamedTypeArg() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter, ImmutableSet.of("MissingKey"));
    ObjectType arrType = reg.getNativeObjectType(JSTypeNative.ARRAY_TYPE);
    ObjectType objType = reg.getNativeObjectType(JSTypeNative.OBJECT_TYPE);
    ObjectType promiseRaw;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      promiseRaw =
          reg.createConstructorType(
                  "MyPromise",
                  null,
                  null,
                  null,
                  ImmutableList.of(reg.createTemplateType("T"), reg.createTemplateType("U")),
                  false)
              .getInstanceType();
    }
    StaticTypedScope emptyScope = MapBasedScope.emptyScope();

    NamedType childrenRefAlias;
    TemplatizedType childrenOrig;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      reg.declareType(null, "MyPromise", promiseRaw);

      childrenRefAlias =
          (NamedType) reg.createNamedType(emptyScope, "Node.ChildrenReference", "a.js", 31, 0);

      JSType childrenParamNamed = reg.createNamedType(emptyScope, "Node.Children", "a.js", 10, 0);
      JSType nodeRec = reg.createRecordType(ImmutableMap.of("children", childrenParamNamed));
      reg.declareType(null, "Node", nodeRec);

      JSType nodeRefNamed = reg.createNamedType(emptyScope, "Node", "a.js", 20, 0);
      JSType arrNode = reg.createTemplatizedType(arrType, ImmutableList.of(nodeRefNamed));
      NamedType promiseNamed =
          NamedType.builder(reg, "MyPromise")
              .setScope(emptyScope)
              .setResolutionKind(NamedType.ResolutionKind.TYPE_NAME)
              .setErrorReportingLocation("a.js", 21, 0)
              .setTemplateTypes(ImmutableList.of(arrNode))
              .build();
      reg.declareType(null, "Node.ChildrenReference", promiseNamed);

      JSType missingKey = reg.createNamedType(emptyScope, "MissingKey", "a.js", 30, 0);
      childrenOrig =
          reg.createTemplatizedType(objType, ImmutableList.of(missingKey, childrenRefAlias));
      reg.declareType(null, "Node.Children", childrenOrig);
    }

    JSType rebuiltChildren = childrenOrig.resolve(errorReporter);
    assertThat(rebuiltChildren).isNotSameInstanceAs(childrenOrig);

    ImmutableList<JSType> rebuiltArgs = rebuiltChildren.toMaybeTemplatizedType().getTemplateTypes();
    assertThat(rebuiltArgs).hasSize(2);
    assertThat(rebuiltArgs.get(0).toString()).isEqualTo("NoResolvedType<MissingKey>");
    assertThat(rebuiltArgs.get(1)).isSameInstanceAs(childrenRefAlias);

    JSType referenced = childrenRefAlias.getReferencedType();
    while (referenced.isNamedType()) {
      referenced = ((NamedType) referenced).getReferencedType();
    }
    TemplatizedType unwrapped = referenced.toMaybeTemplatizedType();
    assertThat(unwrapped).isNotNull();
    assertType(unwrapped.getReferencedType()).isEqualTo(promiseRaw);
    assertThat(unwrapped.getTemplateTypes()).hasSize(2);
    assertType(unwrapped.getTemplateTypes().get(0).toMaybeTemplatizedType().getReferencedType())
        .isEqualTo(arrType);
  }

  @Test
  public void testGetPropertyTypePartialReplacementPreservesUnmappedTemplateKey() {
    TemplateType tplS = registry.createTemplateType("S");
    TemplateType tplT = registry.createTemplateType("T");
    TemplateType tplU = registry.createTemplateType("U");
    StaticTypedScope emptyScope = MapBasedScope.emptyScope();

    ObjectType subInst;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      JSType fwdSuper = registry.createNamedType(emptyScope, "SuperSignal", "signal.js", 1, 0);
      FunctionType subCtor =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("SubSignal")
              .withTemplateKeys(ImmutableList.of(tplT, tplU))
              .withPrototypeBasedOn(fwdSuper.toMaybeObjectType())
              .build();
      subInst = subCtor.getInstanceType();
      assertThat(subInst.defineDeclaredProperty("mapped", tplT, null)).isTrue();
      assertThat(subInst.defineDeclaredProperty("unfilled", tplU, null)).isTrue();

      FunctionType superCtor =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("SuperSignal")
              .withTemplateKeys(ImmutableList.of(tplS))
              .build();
      ObjectType superInst = superCtor.getInstanceType();
      assertThat(superInst.defineDeclaredProperty("value", tplS, null)).isTrue();
      registry.declareType(null, "SuperSignal", superInst);
    }

    TemplatizedType tmpl = registry.createTemplatizedType(subInst, ImmutableList.of(NUMBER_TYPE));

    JSType mapped = tmpl.getPropertyType("mapped");
    assertThat(mapped.toString()).isEqualTo("number");

    JSType inheritedUnmapped = tmpl.getPropertyType("value");
    assertThat(inheritedUnmapped.isTemplateType()).isTrue();
    assertThat(inheritedUnmapped.toString()).isEqualTo("S");
    assertThat(inheritedUnmapped).isSameInstanceAs(tplS);

    JSType unfilled = tmpl.getPropertyType("unfilled");
    assertThat(unfilled.isUnknownType()).isTrue();
    assertThat(unfilled.isTemplateType()).isFalse();

    ObjectType directObj = registry.createAnonymousObjectType(null);
    directObj.defineDeclaredProperty("unmapped_direct", tplS, null);
    TemplatizedType directTmpl = registry.createTemplatizedType(directObj, ImmutableList.of());
    JSType directProp = directTmpl.getPropertyType("unmapped_direct");
    assertThat(directProp.isTemplateType()).isTrue();
  }

  @Test
  public void testHasAnyTemplateTypesAndFindPropertyType() {
    TemplatizedType arrNum = registry.createTemplatizedType(ARRAY_TYPE, NUMBER_TYPE);
    assertThat(arrNum.hasAnyTemplateTypes()).isFalse();

    TemplateType tplUnbounded = registry.createTemplateType("TUnbounded");
    TemplatizedType arrTpl = registry.createTemplatizedType(ARRAY_TYPE, tplUnbounded);
    assertThat(arrTpl.hasAnyTemplateTypes()).isTrue();

    TemplateType tplK1 = registry.createTemplateType("K1");
    TemplateType tplK2 = registry.createTemplateType("K2");
    ObjectType noNextObj;
    ObjectType hasNextObj;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      FunctionType noNextCtor =
          registry.createConstructorType(
              "NoNext", null, null, null, ImmutableList.of(tplK1), false);
      FunctionType hasNextCtor =
          registry.createConstructorType(
              "HasNext", null, null, null, ImmutableList.of(tplK2), false);
      noNextObj = noNextCtor.getInstanceType();
      hasNextObj = hasNextCtor.getInstanceType();
      FunctionType nextFn = FunctionType.builder(registry).withReturnType(NUMBER_TYPE).build();
      assertThat(hasNextObj.defineDeclaredProperty("next", nextFn, null)).isTrue();
    }

    TemplatizedType noNextNum = registry.createTemplatizedType(noNextObj, NUMBER_TYPE);
    TemplatizedType hasNextNum = registry.createTemplatizedType(hasNextObj, NUMBER_TYPE);
    assertThat(noNextNum.findPropertyType("next")).isNull();
    JSType nextProp = hasNextNum.findPropertyType("next");
    assertThat(nextProp).isNotNull();
    assertThat(nextProp.isUnknownType()).isFalse();
    assertThat(nextProp.isFunctionType()).isTrue();

    assertThat(hasNextObj.defineDeclaredProperty("lateProp", STRING_TYPE, null)).isTrue();
    assertType(hasNextNum.findPropertyType("lateProp")).isEqualTo(STRING_TYPE);
  }

  @Test
  public void testTemplatizedPrototypeIsNotNominalAndEquality() {
    TemplateType keyT = registry.createTemplateType("T");
    FunctionType fooCtor;
    ObjectType fooInst;
    PrototypeObjectType fooProto;
    PrototypeObjectType standaloneProto;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      fooCtor =
          registry.createConstructorType("Foo", null, null, null, ImmutableList.of(keyT), false);
      fooInst = fooCtor.getInstanceType();
      fooProto =
          PrototypeObjectType.builder(registry)
              .setName("Foo.prototype")
              .setTemplateTypeMap(fooInst.getTemplateTypeMap())
              .setTemplateParamCount(1)
              .build();
      fooCtor.setPrototype(fooProto, null);

      TemplateTypeMap tmap =
          registry
              .getEmptyTemplateTypeMap()
              .copyWithExtension(ImmutableList.of(keyT), ImmutableList.of());
      standaloneProto =
          PrototypeObjectType.builder(registry)
              .setName("Foo.prototype")
              .setTemplateTypeMap(tmap)
              .setTemplateParamCount(1)
              .build();
    }

    TemplatizedType fooNum = registry.createTemplatizedType(fooInst, NUMBER_TYPE);
    assertThat(fooNum.isNominalType()).isTrue();

    TemplatizedType fooProtoNum = registry.createTemplatizedType(fooProto, NUMBER_TYPE);
    TemplatizedType fooProtoStr = registry.createTemplatizedType(fooProto, STRING_TYPE);
    assertThat(fooProtoNum.isNominalType()).isFalse();
    assertType(fooProtoNum).isEqualTo(fooProtoNum);
    assertType(fooProtoNum).isNotEqualTo(fooProtoStr);

    // A named PrototypeObjectType without an owner constructor must also remain non-nominal when
    // templatized.
    assertThat(standaloneProto.isNominalType()).isFalse();
    TemplatizedType tpNum1 =
        new TemplatizedType(registry, standaloneProto, ImmutableList.of(NUMBER_TYPE));
    TemplatizedType tpNum2 =
        new TemplatizedType(registry, standaloneProto, ImmutableList.of(NUMBER_TYPE));
    TemplatizedType tpStr =
        new TemplatizedType(registry, standaloneProto, ImmutableList.of(STRING_TYPE));
    assertThat(tpNum1).isNotSameInstanceAs(tpNum2);
    assertThat(tpNum1.isNominalType()).isFalse();
    assertType(tpNum1).isEqualTo(tpNum1);
    assertType(tpNum1).isNotEqualTo(tpStr);
    // Distinct non-nominal TemplatizedType wrappers on a PrototypeObjectType compare unequal
    // because EqualityChecker unwraps the left wrapper to standaloneProto ([T -> ?] != [T ->
    // number]).
    assertType(tpNum1).isNotEqualTo(tpNum2);
  }

  @Test
  public void testPropertyAndJsDocForwardingForTemplatizedProxyReferents() {
    // 1. TemplateType referent (referencing UnknownType): defining a property is a no-op.
    TemplateType unboundTpl = registry.createTemplateType("T");
    TemplatizedType tmplOfUnbound = registry.createTemplatizedType(unboundTpl, ImmutableList.of());
    assertThat(tmplOfUnbound.defineDeclaredProperty("prop", STRING_TYPE, null)).isTrue();
    assertThat(tmplOfUnbound.hasOwnProperty("prop")).isFalse();

    // 2. Concrete-object ProxyObjectType referent: exposes existing properties and JSDoc from
    // BaseObj and forwards new property definitions to BaseObj without clobbering.
    ObjectType baseObj = registry.createAnonymousObjectType(null);
    baseObj.defineDeclaredProperty("existing", NUMBER_TYPE, null);
    JSDocInfo.Builder docBuilder = JSDocInfo.builder();
    docBuilder.recordDeprecated();
    baseObj.setJSDocInfo(docBuilder.build());

    ProxyObjectType proxy = new ProxyObjectType(registry, baseObj);
    TemplatizedType tmplOfProxy = registry.createTemplatizedType(proxy, ImmutableList.of());
    assertThat(tmplOfProxy.hasOwnProperty("existing")).isTrue();
    assertThat(tmplOfProxy.getJSDocInfo()).isNotNull();
    assertThat(tmplOfProxy.getJSDocInfo().isDeprecated()).isTrue();
    assertThat(tmplOfProxy.defineDeclaredProperty("proxyProp", STRING_TYPE, null)).isTrue();
    assertThat(baseObj.hasOwnProperty("existing")).isTrue();
    assertThat(baseObj.hasOwnProperty("proxyProp")).isTrue();
    assertThat(baseObj.getJSDocInfo().isDeprecated()).isTrue();

    // 3. Non-object (Union) ProxyObjectType referent: property definition is a silent no-op
    // (referencedObjType == null).
    JSType unionReferent = registry.createUnionType(STRING_TYPE, NUMBER_TYPE);
    ProxyObjectType unionProxy = new ProxyObjectType(registry, unionReferent);
    TemplatizedType tmplOfUnion = registry.createTemplatizedType(unionProxy, ImmutableList.of());
    assertThat(tmplOfUnion.defineDeclaredProperty("ignored", NUMBER_TYPE, null)).isTrue();
    assertThat(tmplOfUnion.hasOwnProperty("ignored")).isFalse();

    // 4. Nested TemplatizedType -> TemplatizedType -> concrete ObjectType forwards mutations.
    TemplatizedType innerTmpl = registry.createTemplatizedType(baseObj, ImmutableList.of());
    TemplatizedType outerTmpl = registry.createTemplatizedType(innerTmpl, ImmutableList.of());
    assertThat(outerTmpl.defineDeclaredProperty("nestedProp", NUMBER_TYPE, null)).isTrue();
    assertThat(baseObj.hasOwnProperty("nestedProp")).isTrue();

    // 5. EnumElementType referent: property definition is a no-op and JSDoc forwards to the enum
    // element type.
    EnumType enumType =
        EnumType.builder(registry).setName("MyEnum").setElementType(NUMBER_TYPE).build();
    EnumElementType elemType = enumType.getElementsType();
    TemplatizedType tmplOfEnumElem = registry.createTemplatizedType(elemType, ImmutableList.of());
    assertThat(tmplOfEnumElem.defineDeclaredProperty("ignoredElemProp", NUMBER_TYPE, null))
        .isTrue();
    assertThat(elemType.hasOwnProperty("ignoredElemProp")).isFalse();
    JSDocInfo.Builder elemDocBuilder = JSDocInfo.builder();
    elemDocBuilder.recordDeprecated();
    tmplOfEnumElem.setJSDocInfo(elemDocBuilder.build());
    assertThat(elemType.getJSDocInfo()).isNotNull();
    assertThat(elemType.getJSDocInfo().isDeprecated()).isTrue();
  }

  @Test
  public void testProxyObjectTypeGetPropertyTypeOnTemplatizedReferent() {
    TemplateType templateT = registry.createTemplateType("T");
    ObjectType rawBox;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      FunctionType boxCtor =
          registry.createConstructorType(
              "Box", null, null, null, ImmutableList.of(templateT), false);
      rawBox = boxCtor.getInstanceType();
      assertThat(rawBox.defineDeclaredProperty("value", templateT, null)).isTrue();
    }

    TemplatizedType boxOfNumber = registry.createTemplatizedType(rawBox, NUMBER_TYPE);
    assertType(boxOfNumber.getPropertyType("value")).isEqualTo(NUMBER_TYPE);

    ProxyObjectType proxy = new ProxyObjectType(registry, boxOfNumber);
    assertType(proxy.getPropertyType("value")).isEqualTo(NUMBER_TYPE);

    // FunctionType referent: lazily defined `call` signature delegates through proxy.
    FunctionType fn = registry.createFunctionType(NUMBER_TYPE, STRING_TYPE);
    ProxyObjectType fnProxy = new ProxyObjectType(registry, fn);
    assertThat(fnProxy.getPropertyType("call").toString()).isEqualTo("function(?, string): number");

    // Non-object and special referents preserve ObjectType.getPropertyType fallback semantics.
    ProxyObjectType unionProxy =
        new ProxyObjectType(registry, registry.createUnionType(STRING_TYPE, NUMBER_TYPE));
    assertType(unionProxy.getPropertyType("missing")).isEqualTo(UNKNOWN_TYPE);

    ProxyObjectType noTypeProxy = new ProxyObjectType(registry, NO_TYPE);
    assertType(noTypeProxy.getPropertyType("missing")).isEqualTo(NO_TYPE);

    ProxyObjectType checkedUnknownProxy = new ProxyObjectType(registry, CHECKED_UNKNOWN_TYPE);
    assertType(checkedUnknownProxy.getPropertyType("missing")).isEqualTo(CHECKED_UNKNOWN_TYPE);
  }

  @Test
  public void testUserTypeTemplateParamInvariance() {
    ObjectType boxInst;
    ObjectType myThenableInst;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      TemplateType userTypeKey = registry.createTemplateType("TYPE");
      assertThat(userTypeKey).isNotSameInstanceAs(registry.getIThenableTemplate());
      boxInst = createGenericCtor("UserBox", userTypeKey).getInstanceType();

      TemplateType tKey = registry.createTemplateType("T");
      FunctionType myThenableCtor = createGenericCtor("MyThenable", tKey);
      myThenableCtor.setImplementedInterfaces(
          ImmutableList.of(
              createTemplatizedType(
                  registry.getNativeObjectType(JSTypeNative.I_THENABLE_TYPE), tKey)));
      myThenableInst = myThenableCtor.getInstanceType();
    }

    TemplatizedType boxStr = createTemplatizedType(boxInst, STRING_TYPE);
    TemplatizedType boxNumStr = createTemplatizedType(boxInst, NUMBER_STRING);
    assertType(boxStr).isNotSubtypeOf(boxNumStr);
    assertType(boxNumStr).isNotSubtypeOf(boxStr);

    TemplatizedType thenStr = createTemplatizedType(myThenableInst, STRING_TYPE);
    TemplatizedType thenNumStr = createTemplatizedType(myThenableInst, NUMBER_STRING);
    assertType(thenStr).isSubtypeOf(thenNumStr);
    assertType(thenNumStr).isNotSubtypeOf(thenStr);
  }

  @Test
  public void testNestedGenericInterfaceSpecialization() {
    ObjectType boxInst;
    ObjectType ifaceInst;
    ObjectType jInst;
    ObjectType implInst;
    ObjectType dualInst;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      boxInst = createGenericCtor("Box", registry.createTemplateType("B")).getInstanceType();
      ifaceInst = createGenericInterface("I", registry.createTemplateType("U")).getInstanceType();

      // interface J<T> extends I<Box<T>>
      TemplateType jT = registry.createTemplateType("JT");
      FunctionType jCtor = createGenericInterface("J", jT);
      jCtor.setExtendedInterfaces(
          ImmutableList.of(createTemplatizedType(ifaceInst, createTemplatizedType(boxInst, jT))));
      jInst = jCtor.getInstanceType();

      // class Impl<T> implements J<Box<T>>
      TemplateType implT = registry.createTemplateType("ImplT");
      FunctionType implCtor = createGenericCtor("Impl", implT);
      implCtor.setImplementedInterfaces(
          ImmutableList.of(createTemplatizedType(jInst, createTemplatizedType(boxInst, implT))));
      implInst = implCtor.getInstanceType();

      // class Dual<T> implements I<Box<T>>, I<number>
      TemplateType dualT = registry.createTemplateType("DualT");
      FunctionType dualCtor = createGenericCtor("Dual", dualT);
      dualCtor.setImplementedInterfaces(
          ImmutableList.of(
              createTemplatizedType(ifaceInst, createTemplatizedType(boxInst, dualT)),
              createTemplatizedType(ifaceInst, NUMBER_TYPE)));
      dualInst = dualCtor.getInstanceType();
    }

    TemplatizedType boxStr = createTemplatizedType(boxInst, STRING_TYPE);
    TemplatizedType boxNum = createTemplatizedType(boxInst, NUMBER_TYPE);
    TemplatizedType iBoxStr = createTemplatizedType(ifaceInst, boxStr);
    TemplatizedType iBoxNum = createTemplatizedType(ifaceInst, boxNum);
    TemplatizedType iBoxNumStr =
        createTemplatizedType(ifaceInst, createTemplatizedType(boxInst, NUMBER_STRING));

    TemplatizedType jStr = createTemplatizedType(jInst, STRING_TYPE);
    assertThat(jStr.getCtorExtendedInterfaces()).containsExactly(iBoxStr);
    assertType(jStr).isSubtypeOf(iBoxStr);
    assertType(jStr).isNotSubtypeOf(iBoxNum);
    assertType(jStr).isNotSubtypeOf(iBoxNumStr);

    TemplatizedType implStr = createTemplatizedType(implInst, STRING_TYPE);
    assertType(implStr)
        .isSubtypeOf(createTemplatizedType(ifaceInst, createTemplatizedType(boxInst, boxStr)));
    assertType(implStr)
        .isNotSubtypeOf(createTemplatizedType(ifaceInst, createTemplatizedType(boxInst, boxNum)));

    TemplatizedType dualStr = createTemplatizedType(dualInst, STRING_TYPE);
    assertType(dualStr).isSubtypeOf(iBoxStr);
    assertType(dualStr).isSubtypeOf(createTemplatizedType(ifaceInst, NUMBER_TYPE));
    assertType(dualStr).isNotSubtypeOf(iBoxNum);
    assertType(dualStr).isNotSubtypeOf(iBoxNumStr);
  }

  private FunctionType createGenericCtor(String name, TemplateType key) {
    return FunctionType.builder(registry)
        .forConstructor()
        .withName(name)
        .withTemplateKeys(key)
        .build();
  }

  private FunctionType createGenericInterface(String name, TemplateType key) {
    return FunctionType.builder(registry)
        .forInterface()
        .withName(name)
        .withTemplateKeys(key)
        .build();
  }
}
