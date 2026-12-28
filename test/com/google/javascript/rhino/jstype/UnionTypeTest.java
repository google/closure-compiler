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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.truth.Correspondence;
import com.google.javascript.jscomp.base.JSCompObjects;
import com.google.javascript.jscomp.base.Tri;
import com.google.javascript.rhino.Outcome;
import com.google.javascript.rhino.jstype.JSType.TypePair;
import com.google.javascript.rhino.testing.Asserts;
import com.google.javascript.rhino.testing.BaseJSTypeTestCase;
import com.google.javascript.rhino.testing.MapBasedScope;
import com.google.javascript.rhino.testing.TestErrorReporter;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class UnionTypeTest extends BaseJSTypeTestCase {
  private static final MapBasedScope EMPTY_SCOPE = MapBasedScope.emptyScope();

  private ObjectType base;
  private ObjectType sub1;
  private ObjectType sub2;
  private ObjectType sub3;
  private ObjectType baseNameConflict;

  @Before
  public void setUp() throws Exception {

    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      this.base =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Base")
              .build()
              .getInstanceType();
      this.baseNameConflict =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Base")
              .build()
              .getInstanceType();
      this.sub1 =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Sub1")
              .withPrototypeBasedOn(base)
              .build()
              .getInstanceType();
      this.sub2 =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Sub2")
              .withPrototypeBasedOn(base)
              .build()
              .getInstanceType();
      this.sub3 =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Sub3")
              .withPrototypeBasedOn(base)
              .build()
              .getInstanceType();
    }
  }

  /**
   * Assert that a type can assign to itself.
   */
  private void assertTypeCanAssignToItself(JSType type) {
    assertThat(type.isSubtypeOf(type)).isTrue();
  }

  /** Tests the behavior of variants type. */
  @SuppressWarnings("checked")
  @Test
  public void testUnionType() {
    UnionType nullOrString =
        (UnionType) createUnionType(NULL_TYPE, STRING_OBJECT_TYPE);
    UnionType stringOrNull =
        (UnionType) createUnionType(STRING_OBJECT_TYPE, NULL_TYPE);

    assertType(stringOrNull).isEqualTo(nullOrString);
    assertType(nullOrString).isEqualTo(stringOrNull);

    assertTypeCanAssignToItself(createUnionType(VOID_TYPE, NUMBER_TYPE));
    assertTypeCanAssignToItself(
        createUnionType(NUMBER_TYPE, STRING_TYPE, OBJECT_TYPE));
    assertTypeCanAssignToItself(createUnionType(NUMBER_TYPE, BOOLEAN_TYPE));
    assertTypeCanAssignToItself(createUnionType(VOID_TYPE));

    // findPropertyType
    assertType(nullOrString.findPropertyType("length")).isEqualTo(NUMBER_TYPE);
    assertThat(nullOrString.findPropertyType("lengthx")).isNull();

    Asserts.assertResolvesToSame(nullOrString);
  }

  @Test
  public void testUnionOfNullAndUnresolvedNamedType() {
    errorReporter.expectAllWarnings("Bad type annotation. Unknown type not.resolved.named.type");
    NamedType unresolvedNamedType =
        registry.createNamedType(EMPTY_SCOPE, "not.resolved.named.type", "", -1, -1);
    UnionType nullOrUnknown = (UnionType) createUnionType(NULL_TYPE, unresolvedNamedType);
    assertThat(nullOrUnknown.isUnknownType()).isTrue();
    assertType(NULL_TYPE.getLeastSupertype(nullOrUnknown)).isEqualTo(nullOrUnknown);
    assertType(nullOrUnknown.getLeastSupertype(NULL_TYPE)).isEqualTo(nullOrUnknown);
    assertType(NULL_TYPE.getGreatestSubtype(nullOrUnknown)).isEqualTo(NULL_TYPE);
    assertType(nullOrUnknown.getGreatestSubtype(NULL_TYPE)).isEqualTo(NULL_TYPE);

    assertThat(NULL_TYPE.differsFrom(nullOrUnknown)).isTrue();
    assertThat(nullOrUnknown.differsFrom(NULL_TYPE)).isTrue();
    assertThat(nullOrUnknown.differsFrom(unresolvedNamedType)).isFalse();

    assertThat(NULL_TYPE.isSubtypeOf(nullOrUnknown)).isTrue();
    assertThat(unresolvedNamedType.isSubtype(nullOrUnknown)).isTrue();
    assertThat(nullOrUnknown.isSubtype(NULL_TYPE)).isTrue();

    assertType(nullOrUnknown.restrictByNotNullOrUndefined())
        .isEqualTo(unresolvedNamedType);
  }

  /** Tests {@link JSType#getGreatestSubtype(JSType)} on union types. */
  @Test
  public void testGreatestSubtypeUnionTypes1() {
    assertType(createNullableType(STRING_TYPE).getGreatestSubtype(createNullableType(NUMBER_TYPE)))
        .isEqualTo(NULL_TYPE);
  }

  /** Tests {@link JSType#getGreatestSubtype(JSType)} on union types. */
  @SuppressWarnings("checked")
  @Test
  public void testGreatestSubtypeUnionTypes2() {
    UnionType subUnion = (UnionType) createUnionType(sub1, sub2);
    assertType(subUnion.getGreatestSubtype(base)).isEqualTo(subUnion);
  }

  /** Tests {@link JSType#getGreatestSubtype(JSType)} on union types. */
  @SuppressWarnings("checked")
  @Test
  public void testGreatestSubtypeUnionTypes3() {
    // (number,undefined,null)
    UnionType nullableOptionalNumber =
        (UnionType) createUnionType(NULL_TYPE, VOID_TYPE, NUMBER_TYPE);
    // (null,undefined)
    UnionType nullUndefined =
        (UnionType) createUnionType(VOID_TYPE, NULL_TYPE);
    assertType(nullUndefined.getGreatestSubtype(nullableOptionalNumber))
        .isEqualTo(nullUndefined);
    assertType(nullableOptionalNumber.getGreatestSubtype(nullUndefined))
        .isEqualTo(nullUndefined);
  }

  /** Tests {@link JSType#getGreatestSubtype(JSType)} on union types. */
  @Test
  public void testGreatestSubtypeUnionTypes4() {
    UnionType union = (UnionType) createUnionType(NULL_TYPE, sub1, sub2);
    assertType(union.getGreatestSubtype(base)).isEqualTo(createUnionType(sub1, sub2));
  }

  /** Tests {@link JSType#getGreatestSubtype(JSType)} on union types. */
  @Test
  public void testGreatestSubtypeUnionTypes5() {
    JSType subUnion = createUnionType(sub1, sub2);
    assertType(subUnion.getGreatestSubtype(STRING_OBJECT_TYPE))
        .isEqualTo(NO_OBJECT_TYPE);
  }

  /** Tests subtyping of union types. */
  @Test
  public void testSubtypingUnionTypes() {
    // subtypes
    assertThat(BOOLEAN_TYPE.isSubtypeOf(createUnionType(BOOLEAN_TYPE, STRING_TYPE))).isTrue();
    assertThat(
            createUnionType(BOOLEAN_TYPE, STRING_TYPE)
                .isSubtypeOf(createUnionType(BOOLEAN_TYPE, STRING_TYPE)))
        .isTrue();
    assertThat(
            createUnionType(BOOLEAN_TYPE, STRING_TYPE)
                .isSubtypeOf(createUnionType(BOOLEAN_TYPE, STRING_TYPE, NULL_TYPE)))
        .isTrue();
    assertThat(
            createUnionType(BOOLEAN_TYPE, STRING_TYPE)
                .isSubtypeOf(createUnionType(BOOLEAN_TYPE, STRING_TYPE, NULL_TYPE)))
        .isTrue();
    assertThat(
            createUnionType(BOOLEAN_TYPE)
                .isSubtypeOf(createUnionType(BOOLEAN_TYPE, STRING_TYPE, NULL_TYPE)))
        .isTrue();
    assertThat(
            createUnionType(STRING_TYPE)
                .isSubtypeOf(createUnionType(BOOLEAN_TYPE, STRING_TYPE, NULL_TYPE)))
        .isTrue();
    assertThat(createUnionType(STRING_TYPE, NULL_TYPE).isSubtypeOf(ALL_TYPE)).isTrue();
    assertThat(createUnionType(DATE_TYPE, REGEXP_TYPE).isSubtypeOf(OBJECT_TYPE)).isTrue();
    assertThat(createUnionType(sub1, sub2).isSubtypeOf(base)).isTrue();
    assertThat(createUnionType(sub1, sub2).isSubtypeOf(OBJECT_TYPE)).isTrue();

    // not subtypes
    assertThat(createUnionType(STRING_TYPE, NULL_TYPE).isSubtypeOf(NO_TYPE)).isFalse();
    assertThat(createUnionType(STRING_TYPE, NULL_TYPE).isSubtypeOf(NO_OBJECT_TYPE)).isFalse();
    assertThat(createUnionType(NO_OBJECT_TYPE, NULL_TYPE).isSubtypeOf(OBJECT_TYPE)).isFalse();

    // defined unions
    assertThat(NUMBER_TYPE.isSubtypeOf(OBJECT_NUMBER_STRING)).isTrue();
    assertThat(OBJECT_TYPE.isSubtypeOf(OBJECT_NUMBER_STRING)).isTrue();
    assertThat(STRING_TYPE.isSubtypeOf(OBJECT_NUMBER_STRING)).isTrue();
    assertThat(NO_OBJECT_TYPE.isSubtypeOf(OBJECT_NUMBER_STRING)).isTrue();

    assertThat(NUMBER_TYPE.isSubtypeOf(NUMBER_STRING_BOOLEAN)).isTrue();
    assertThat(BOOLEAN_TYPE.isSubtypeOf(NUMBER_STRING_BOOLEAN)).isTrue();
    assertThat(STRING_TYPE.isSubtypeOf(NUMBER_STRING_BOOLEAN)).isTrue();

    assertThat(NUMBER_TYPE.isSubtypeOf(OBJECT_NUMBER_STRING_BOOLEAN)).isTrue();
    assertThat(OBJECT_TYPE.isSubtypeOf(OBJECT_NUMBER_STRING_BOOLEAN)).isTrue();
    assertThat(STRING_TYPE.isSubtypeOf(OBJECT_NUMBER_STRING_BOOLEAN)).isTrue();
    assertThat(BOOLEAN_TYPE.isSubtypeOf(OBJECT_NUMBER_STRING_BOOLEAN)).isTrue();
    assertThat(NO_OBJECT_TYPE.isSubtypeOf(OBJECT_NUMBER_STRING_BOOLEAN)).isTrue();
  }

  /**
   * Tests that special union types can assign to other types. Unions containing the unknown type
   * should be able to assign to any other type.
   */
  @SuppressWarnings("checked")
  @Test
  public void testSpecialUnionCanAssignTo() {
    // autoboxing quirks
    UnionType numbers = (UnionType) createUnionType(NUMBER_TYPE, NUMBER_OBJECT_TYPE);
    assertThat(numbers.isSubtype(NUMBER_TYPE)).isFalse();
    assertThat(numbers.isSubtype(NUMBER_OBJECT_TYPE)).isFalse();
    assertThat(numbers.isSubtype(sub1)).isFalse();

    UnionType strings = (UnionType) createUnionType(STRING_OBJECT_TYPE, STRING_TYPE);
    assertThat(strings.isSubtype(STRING_TYPE)).isFalse();
    assertThat(strings.isSubtype(STRING_OBJECT_TYPE)).isFalse();
    assertThat(strings.isSubtype(DATE_TYPE)).isFalse();

    UnionType booleans = (UnionType) createUnionType(BOOLEAN_OBJECT_TYPE, BOOLEAN_TYPE);
    assertThat(booleans.isSubtype(BOOLEAN_TYPE)).isFalse();
    assertThat(booleans.isSubtype(BOOLEAN_OBJECT_TYPE)).isFalse();
    assertThat(booleans.isSubtype(REGEXP_TYPE)).isFalse();

    // unknown quirks
    JSType unknown = createUnionType(UNKNOWN_TYPE, DATE_TYPE);
    assertThat(unknown.isSubtypeOf(STRING_TYPE)).isTrue();

    // all members need to be assignable to
    UnionType stringDate = (UnionType) createUnionType(STRING_OBJECT_TYPE, DATE_TYPE);
    assertThat(stringDate.isSubtype(OBJECT_TYPE)).isTrue();
    assertThat(stringDate.isSubtype(STRING_OBJECT_TYPE)).isFalse();
    assertThat(stringDate.isSubtype(DATE_TYPE)).isFalse();
  }

  /** Tests the factory method {@link JSTypeRegistry#createUnionType(JSType...)}. */
  @SuppressWarnings("checked")
  @Test
  public void testCreateUnionType() {
    // number
    UnionType optNumber =
        (UnionType) registry.createUnionType(NUMBER_TYPE, DATE_TYPE);
    assertThat(optNumber.contains(NUMBER_TYPE)).isTrue();
    assertThat(optNumber.contains(DATE_TYPE)).isTrue();

    // union
    UnionType optUnion =
        (UnionType) registry.createUnionType(REGEXP_TYPE,
            registry.createUnionType(STRING_OBJECT_TYPE, DATE_TYPE));
    assertThat(optUnion.contains(DATE_TYPE)).isTrue();
    assertThat(optUnion.contains(STRING_OBJECT_TYPE)).isTrue();
    assertThat(optUnion.contains(REGEXP_TYPE)).isTrue();
  }

  @Test
  public void testUnionWithUnknown() {
    assertThat(createUnionType(UNKNOWN_TYPE, NULL_TYPE).isUnknownType()).isTrue();
  }

  @Test
  public void testGetRestrictedUnion1() {
    UnionType numStr = (UnionType) createUnionType(NUMBER_TYPE, STRING_TYPE);
    assertType(numStr.getRestrictedUnion(NUMBER_TYPE)).isEqualTo(STRING_TYPE);
  }

  @Test
  public void testGetRestrictedUnion2() {
    UnionType numStr = (UnionType) createUnionType(NULL_TYPE, sub1, sub2);
    assertType(numStr.getRestrictedUnion(base)).isEqualTo(NULL_TYPE);
  }

  @Test
  public void testEquals() {
    UnionType type = (UnionType) createUnionType(NUMBER_TYPE, STRING_TYPE);
    assertThat(type.equals(null)).isFalse();
    assertThat(type.equals(type)).isTrue();
  }

  @Test
  public void testProxyUnionType() {
    UnionType stringOrNumber =
        (UnionType) createUnionType(NUMBER_TYPE, STRING_TYPE);
    UnionType stringOrBoolean =
        (UnionType) createUnionType(BOOLEAN_TYPE, STRING_TYPE);

    assertThat(stringOrNumber.getLeastSupertype(stringOrBoolean).toString())
        .isEqualTo("(boolean|number|string)");
    assertThat(stringOrNumber.getGreatestSubtype(stringOrBoolean).toString()).isEqualTo("string");
    assertThat(stringOrNumber.testForEquality(stringOrBoolean)).isEqualTo(Tri.UNKNOWN);
    assertThat(stringOrNumber.getTypesUnderEquality(stringOrBoolean).typeA.toString())
        .isEqualTo("(number|string)");
    assertThat(stringOrNumber.getTypesUnderShallowEquality(stringOrBoolean).typeA.toString())
        .isEqualTo("string");
    assertThat(stringOrNumber.getTypesUnderInequality(stringOrBoolean).typeA.toString())
        .isEqualTo("(number|string)");
    assertThat(stringOrNumber.getTypesUnderShallowInequality(stringOrBoolean).typeA.toString())
        .isEqualTo("(number|string)");

    ObjectType stringOrNumberProxy =
        new ProxyObjectType(registry, stringOrNumber);
    ObjectType stringOrBooleanProxy =
        new ProxyObjectType(registry, stringOrBoolean);
    assertThat(stringOrNumberProxy.getLeastSupertype(stringOrBooleanProxy).toString())
        .isEqualTo("(boolean|number|string)");
    assertThat(stringOrNumberProxy.getGreatestSubtype(stringOrBooleanProxy).toString())
        .isEqualTo("string");
    assertThat(stringOrNumberProxy.testForEquality(stringOrBooleanProxy)).isEqualTo(Tri.UNKNOWN);
    assertThat(stringOrNumberProxy.getTypesUnderEquality(stringOrBooleanProxy).typeA.toString())
        .isEqualTo("(number|string)");
    assertThat(
            stringOrNumberProxy.getTypesUnderShallowEquality(stringOrBooleanProxy).typeA.toString())
        .isEqualTo("string");
    assertThat(stringOrNumberProxy.getTypesUnderInequality(stringOrBooleanProxy).typeA.toString())
        .isEqualTo("(number|string)");
    assertThat(
            stringOrNumberProxy
                .getTypesUnderShallowInequality(stringOrBooleanProxy)
                .typeA
                .toString())
        .isEqualTo("(number|string)");
  }

  @Test
  public void testCollapseUnion1() {
    assertThat(registry.createUnionType(NUMBER_TYPE, STRING_TYPE).collapseUnion().toString())
        .isEqualTo("*");
  }

  @Test
  public void testCollapseUnion2() {
    assertThat(registry.createUnionType(UNKNOWN_TYPE, NUMBER_TYPE).collapseUnion().toString())
        .isEqualTo("?");
    assertThat(registry.createUnionType(NUMBER_TYPE, UNKNOWN_TYPE).collapseUnion().toString())
        .isEqualTo("?");
  }

  @Test
  public void testCollapseUnion3() {
    assertThat(registry.createUnionType(ARRAY_TYPE, DATE_TYPE).collapseUnion().toString())
        .isEqualTo("Object");
    assertThat(registry.createUnionType(ARRAY_TYPE, OBJECT_TYPE).collapseUnion().toString())
        .isEqualTo("Object");
    assertThat(registry.createUnionType(base, sub1).collapseUnion().toString()).isEqualTo("Base");
    assertThat(registry.createUnionType(sub1, sub2).collapseUnion().toString()).isEqualTo("Base");
    assertThat(registry.createUnionType(sub1, sub2, sub3).collapseUnion().toString())
        .isEqualTo("Base");
  }

  @Test
  public void testCollapseUnion4() {
    assertThat(registry.createUnionType(OBJECT_TYPE, STRING_TYPE).collapseUnion().toString())
        .isEqualTo("*");
    assertThat(registry.createUnionType(STRING_TYPE, OBJECT_TYPE).collapseUnion().toString())
        .isEqualTo("*");
  }

  @Test
  public void testCollapseProxyUnion() {
    // Make sure we don't unbox the proxy.
    ProxyObjectType type = new ProxyObjectType(registry, OBJECT_TYPE);
    assertThat(type.collapseUnion()).isSameInstanceAs(type);
  }

  @Test
  public void testShallowEquality() {
    assertThat(
            registry
                .createUnionType(ARRAY_TYPE, STRING_TYPE)
                .canTestForShallowEqualityWith(OBJECT_TYPE))
        .isTrue();
  }

  @Test
  public void testUnionOfSingleType_equalToNonUnion() {
    // Create a union of a single type. UnionTypes collapse duplicate elements by default, so we
    // need to put in a proxy type then resolve it to number.

    final UnionType numberUnion;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      NamedType numberProxy =
          NamedType.builder(registry, "NumberProxy")
              .setResolutionKind(NamedType.ResolutionKind.NONE)
              .setReferencedType(NUMBER_TYPE)
              .build();

      numberUnion = (UnionType) registry.createUnionType(NUMBER_TYPE, numberProxy);
    }
    // verify our setup is correct
    assertThat(numberUnion.getAlternates()).hasSize(1);

    assertType(numberUnion).isEqualTo(NUMBER_TYPE);
    assertType(NUMBER_TYPE).isEqualTo(numberUnion);
  }

  @Test
  public void testUnionOfResolvedAlternates_isNotRebuilt_duringResolution() {
    // Given
    assertType(NUMBER_TYPE).isResolved();
    assertType(STRING_TYPE).isResolved();

    // When
    UnionType union;
    ImmutableList<JSType> originalAlternates;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      union = (UnionType) registry.createUnionType(NUMBER_TYPE, STRING_TYPE);
      assertType(union).isUnresolved();

      originalAlternates = union.getAlternates();
    }
    assertType(union).isResolved();

    // Then
    assertThat(originalAlternates).isSameInstanceAs(union.getAlternates());
  }

  @Test
  public void testUnionOfResolvedAlternates_isRebuilt_ifAlternatedAddedWhileUnresolved() {
    // Given
    assertType(NUMBER_TYPE).isResolved();
    UnionType.Builder builder = UnionType.builder(registry).addAlternate(NUMBER_TYPE);

    // When
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      NamedType numberProxy =
          NamedType.builder(registry, "NumberProxy")
              .setResolutionKind(NamedType.ResolutionKind.NONE)
              .setReferencedType(NUMBER_TYPE)
              .build();
      assertType(numberProxy).isUnresolved();

      builder.addAlternate(numberProxy);
    }
    JSType result = builder.build();

    // Then
    assertThat(result.getUnionMembers()).hasSize(1);
    assertType(result).isEqualTo(NUMBER_TYPE);
  }

  @Test
  public void testUnionWithUnresolvedAlternate_isNotRebuilt_ifNoAlternateHasResolved() {
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      NamedType numberProxy =
          NamedType.builder(registry, "NumberProxy")
              .setResolutionKind(NamedType.ResolutionKind.NONE)
              .setReferencedType(NUMBER_TYPE)
              .build();
      assertType(numberProxy).isUnresolved();

      UnionType union = (UnionType) registry.createUnionType(STRING_TYPE, numberProxy);
      assertType(union).isUnresolved();

      // The first read is allowed to rebuild, but the second cannot: no alternate has resolved in
      // between, so a rebuild could not reach a different answer. Rebuilding runs subtype checks
      // that read this same union, so rebuilding on every read is unbounded recursion for types
      // that participate in a cycle.
      ImmutableList<JSType> firstRead = union.getAlternates();
      ImmutableList<JSType> secondRead = union.getAlternates();

      assertThat(secondRead).isSameInstanceAs(firstRead);
    }
  }

  @Test
  public void testUnionWithAlternateThatResolvesToUnion_isStillFlattened() {
    final UnionType union;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      NamedType unionProxy =
          NamedType.builder(registry, "UnionProxy")
              .setResolutionKind(NamedType.ResolutionKind.NONE)
              .setReferencedType(registry.createUnionType(NUMBER_TYPE, BOOLEAN_TYPE))
              .build();

      union = (UnionType) registry.createUnionType(STRING_TYPE, unionProxy);

      // Reading while unresolved must not stop the later flattening. Skipping a rebuild has to be
      // driven by a baseline that tracks the *current* alternates: a rebuild can replace them, and
      // flattening an alternate that resolved to a union can even lower the resolved count.
      ImmutableList<JSType> firstRead = union.getAlternates();
      assertThat(union.getAlternates()).isSameInstanceAs(firstRead);
    }

    assertType(union).isResolved();
    assertThat(union.getAlternates()).containsExactly(STRING_TYPE, NUMBER_TYPE, BOOLEAN_TYPE);
  }

  @Test
  public void testToStringNameConflict() {
    assertThat(createUnionType(base, baseNameConflict).toString()).isEqualTo("(Base|Base)");
  }

  @Test
  public void testUnionResolveUsesResolvedAlternates() {
    JSTypeRegistry reg =
        new JSTypeRegistry(errorReporter, ImmutableSet.of("xid.String", "ns.MissingCtor"));
    JSType strType = reg.getNativeType(JSTypeNative.STRING_TYPE);
    JSType allType = reg.getNativeType(JSTypeNative.ALL_TYPE);
    JSType voidType = reg.getNativeType(JSTypeNative.VOID_TYPE);
    ObjectType arrType = reg.getNativeObjectType(JSTypeNative.ARRAY_TYPE);
    ObjectType objType = reg.getNativeObjectType(JSTypeNative.OBJECT_TYPE);
    ObjectType mapRaw = reg.getNativeObjectType(JSTypeNative.MAP_TYPE);

    TemplatizedType origMap;
    TemplatizedType origObj;
    NamedType fwdNamed;
    UnionType uTypedef;
    UnionType uParam;
    UnionType uFwd;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      JSType strAlias = reg.createNamedType(EMPTY_SCOPE, "StrAlias", "a.js", 1, 0);
      TemplatizedType innerArr = reg.createTemplatizedType(arrType, ImmutableList.of(strAlias));
      origMap = reg.createTemplatizedType(mapRaw, ImmutableList.of(strType, innerArr));
      reg.declareType(null, "StrAlias", strType);

      JSType xidKey = reg.createNamedType(EMPTY_SCOPE, "xid.String", "b.js", 1, 0);
      JSType xidAlt = reg.createNamedType(EMPTY_SCOPE, "xid.String", "b.js", 2, 0);
      origObj = reg.createTemplatizedType(objType, ImmutableList.of(xidKey, allType));

      fwdNamed = (NamedType) reg.createNamedType(EMPTY_SCOPE, "ns.MissingCtor", "c.js", 1, 0);

      uTypedef = (UnionType) reg.createUnionType(origMap, voidType);
      uParam = (UnionType) reg.createUnionType(origObj, xidAlt);
      uFwd = (UnionType) reg.createUnionType(voidType, fwdNamed);
    }

    Correspondence<JSType, JSType> isSameInstance =
        Correspondence.from(JSCompObjects::identical, "is same instance as");

    JSType resolvedMap = origMap.resolve(errorReporter);
    assertThat(resolvedMap).isNotSameInstanceAs(origMap);
    assertThat(uTypedef.getAlternates())
        .comparingElementsUsing(isSameInstance)
        .containsExactly(resolvedMap, voidType);

    JSType resolvedObj = origObj.resolve(errorReporter);
    assertThat(resolvedObj).isNotSameInstanceAs(origObj);
    assertThat(uParam.getAlternates()).comparingElementsUsing(isSameInstance).contains(resolvedObj);
    JSType uParamObj =
        uParam.getAlternates().stream()
            .filter(t -> JSCompObjects.identical(t, resolvedObj))
            .findFirst()
            .orElseThrow();
    JSType uParamTemplateArg = uParamObj.toMaybeTemplatizedType().getTemplateTypes().get(0);
    assertThat(uParamTemplateArg.isNoResolvedType()).isTrue();
    assertThat(uParamTemplateArg.isNamedType()).isFalse();

    // NamedType alternates resolve in place and keep their NamedType wrapper inside unions.
    assertThat(uFwd.getAlternates())
        .comparingElementsUsing(isSameInstance)
        .containsExactly(voidType, fwdNamed);
    assertThat(fwdNamed.isNamedType()).isTrue();
    assertThat(fwdNamed.isNoResolvedType()).isTrue();
    assertThat(fwdNamed.getReferenceName()).isEqualTo("ns.MissingCtor");

    // An unrecognized NamedType inside a union must also stay wrapped instead of collapsing the
    // union to UNKNOWN_TYPE.
    TestErrorReporter unknownReporter = new TestErrorReporter();
    JSTypeRegistry unknownReg = new JSTypeRegistry(unknownReporter);
    JSType unknownVoid = unknownReg.getNativeType(JSTypeNative.VOID_TYPE);
    NamedType unknownNamed;
    JSType unknownUnion;
    try (JSTypeResolver.Closer closer = unknownReg.getResolver().openForDefinition()) {
      unknownNamed =
          (NamedType) unknownReg.createNamedType(EMPTY_SCOPE, "ns.Undeclared", "d.js", 1, 0);
      unknownUnion = unknownReg.createUnionType(unknownVoid, unknownNamed);
    }
    assertThat(unknownUnion.isUnionType()).isTrue();
    assertThat(unknownUnion.toMaybeUnionType().getAlternates())
        .comparingElementsUsing(isSameInstance)
        .containsExactly(unknownVoid, unknownNamed);
    assertThat(unknownNamed.isNamedType()).isTrue();
    assertThat(unknownNamed.isUnknownType()).isTrue();
    assertThat(unknownNamed.getReferenceName()).isEqualTo("ns.Undeclared");
  }

  @Test
  public void testUnionGetAlternatesDuringResolutionUsesResolvedAlternates() {
    JSTypeRegistry reg =
        new JSTypeRegistry(
            errorReporter, ImmutableSet.of("ns.ResolvedFwd", "ns.Trigger", "ns.Other"));
    JSType strType = reg.getNativeType(JSTypeNative.STRING_TYPE);
    JSType voidType = reg.getNativeType(JSTypeNative.VOID_TYPE);
    ObjectType arrType = reg.getNativeObjectType(JSTypeNative.ARRAY_TYPE);

    TemplatizedType origArr;
    NamedType resolvedFwdNamed;
    NamedType otherUnresolved;
    UnionType partialUnion;
    UnionType readyUnion;
    AtomicBoolean callbackRan = new AtomicBoolean(false);
    AtomicReference<ImmutableList<JSType>> midPartialAlternates = new AtomicReference<>();
    AtomicReference<ImmutableList<JSType>> midReadyAlternates = new AtomicReference<>();
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      JSType strAlias = reg.createNamedType(EMPTY_SCOPE, "StrAlias", "a.js", 1, 0);
      origArr = reg.createTemplatizedType(arrType, ImmutableList.of(strAlias));
      reg.declareType(null, "StrAlias", strType);
      resolvedFwdNamed =
          (NamedType) reg.createNamedType(EMPTY_SCOPE, "ns.ResolvedFwd", "a.js", 1, 0);
      NamedType triggerNamed =
          (NamedType) reg.createNamedType(EMPTY_SCOPE, "ns.Trigger", "a.js", 2, 0);
      otherUnresolved = (NamedType) reg.createNamedType(EMPTY_SCOPE, "ns.Other", "a.js", 3, 0);
      partialUnion =
          (UnionType) reg.createUnionType(voidType, origArr, resolvedFwdNamed, otherUnresolved);
      readyUnion = (UnionType) reg.createUnionType(voidType, origArr, resolvedFwdNamed);
      // Read alternates before resolution completes so the initial resolved-count baseline is set.
      assertThat(partialUnion.getAlternates()).hasSize(4);
      assertThat(readyUnion.getAlternates()).hasSize(3);

      // FIFO resolution resolves strAlias, origArr, and resolvedFwdNamed first, then runs
      // triggerNamed's validator before otherUnresolved, partialUnion, or readyUnion resolve.
      assertThat(
              triggerNamed.setValidator(t -> {
                callbackRan.set(true);
                assertThat(origArr.isResolved()).isTrue();
                assertThat(resolvedFwdNamed.isResolved()).isTrue();
                assertThat(resolvedFwdNamed.getResolvedOrSelf())
                    .isNotSameInstanceAs(resolvedFwdNamed);
                assertThat(otherUnresolved.isResolved()).isFalse();
                assertThat(partialUnion.isResolved()).isFalse();
                assertThat(readyUnion.isResolved()).isFalse();
                midPartialAlternates.set(partialUnion.getAlternates());
                midReadyAlternates.set(readyUnion.getAlternates());
                return true;
              }))
          .isTrue();
    }

    assertThat(callbackRan.get()).isTrue();
    Correspondence<JSType, JSType> isSameInstance =
        Correspondence.from(JSCompObjects::identical, "is same instance as");
    JSType resolvedArr = origArr.resolve(errorReporter);
    assertThat(resolvedArr).isNotSameInstanceAs(origArr);

    assertThat(midPartialAlternates.get())
        .comparingElementsUsing(isSameInstance)
        .containsExactly(voidType, resolvedArr, resolvedFwdNamed, otherUnresolved);
    assertThat(midReadyAlternates.get())
        .comparingElementsUsing(isSameInstance)
        .containsExactly(voidType, resolvedArr, resolvedFwdNamed);
    assertThat(readyUnion.getAlternates())
        .comparingElementsUsing(isSameInstance)
        .containsExactly(voidType, resolvedArr, resolvedFwdNamed);
  }

  @Test
  public void testUnionInterningPreservesAlternateOrderAcrossTwoHopMethodCalls() {
    ObjectType immA;
    ObjectType mutA;
    ObjectType immB;
    ObjectType mutB;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      FunctionType immBCtor =
          FunctionType.builder(registry).withName("ImmB").forConstructor().build();
      FunctionType mutBCtor =
          FunctionType.builder(registry).withName("MutB").forConstructor().build();
      FunctionType immACtor =
          FunctionType.builder(registry).withName("ImmA").forConstructor().build();
      FunctionType mutACtor =
          FunctionType.builder(registry).withName("MutA").forConstructor().build();

      immB = immBCtor.getInstanceType();
      mutB = mutBCtor.getInstanceType();
      immA = immACtor.getInstanceType();
      mutA = mutACtor.getInstanceType();

      JSType retImmB = registry.createUnionType(immB, VOID_TYPE);
      JSType retMutB = registry.createUnionType(mutB, VOID_TYPE);
      FunctionType fnImmB =
          FunctionType.builder(registry)
              .withTypeOfThis(immA)
              .withParameters(registry.createParameters())
              .withReturnType(retImmB)
              .build();
      FunctionType fnMutB =
          FunctionType.builder(registry)
              .withTypeOfThis(mutA)
              .withParameters(registry.createParameters())
              .withReturnType(retMutB)
              .build();

      assertThat(immACtor.getPrototype().defineDeclaredProperty("getB", fnImmB, null)).isTrue();
      assertThat(mutACtor.getPrototype().defineDeclaredProperty("getB", fnMutB, null)).isTrue();
    }

    // Seed 2-alt and 3-alt unions with both alternate orders.
    JSType u2ImmFirst = registry.createUnionType(immB, mutB);
    JSType u2MutFirst = registry.createUnionType(mutB, immB);
    assertThat(u2ImmFirst.toMaybeUnionType().getAlternates()).containsExactly(immB, mutB).inOrder();
    assertThat(u2MutFirst.toMaybeUnionType().getAlternates()).containsExactly(mutB, immB).inOrder();

    JSType u3ImmFirst = registry.createUnionType(immB, VOID_TYPE, mutB);
    JSType u3MutFirst = registry.createUnionType(mutB, VOID_TYPE, immB);
    assertThat(u3ImmFirst.toMaybeUnionType().getAlternates())
        .containsExactly(immB, VOID_TYPE, mutB)
        .inOrder();
    assertThat(u3MutFirst.toMaybeUnionType().getAlternates())
        .containsExactly(mutB, VOID_TYPE, immB)
        .inOrder();

    // Looking up getB on (ImmA|MutA) flips return alternates to [MutB, void, ImmB];
    // looking up getB on (MutA|ImmA) flips return alternates to [ImmB, void, MutB].
    JSType recvImmFirst = registry.createUnionType(immA, mutA);
    JSType fnFromImmFirst = recvImmFirst.findPropertyType("getB");
    assertThat(fnFromImmFirst).isNotNull();
    assertThat(
            fnFromImmFirst.toMaybeFunctionType().getReturnType().toMaybeUnionType().getAlternates())
        .containsExactly(mutB, VOID_TYPE, immB)
        .inOrder();

    JSType recvMutFirst = registry.createUnionType(mutA, immA);
    JSType fnFromMutFirst = recvMutFirst.findPropertyType("getB");
    assertThat(fnFromMutFirst).isNotNull();
    assertThat(
            fnFromMutFirst.toMaybeFunctionType().getReturnType().toMaybeUnionType().getAlternates())
        .containsExactly(immB, VOID_TYPE, mutB)
        .inOrder();

    // Exercise BuiltinTypeInterner order sensitivity with internable scalar alternates: opposite
    // insertion orders produce distinct interned unions preserving alternate order, while repeated
    // lookups reuse the cached union instance.
    JSType numStr = registry.createUnionType(NUMBER_TYPE, STRING_TYPE);
    JSType strNum = registry.createUnionType(STRING_TYPE, NUMBER_TYPE);
    assertThat(numStr).isNotSameInstanceAs(strNum);
    assertThat(registry.createUnionType(NUMBER_TYPE, STRING_TYPE)).isSameInstanceAs(numStr);
    assertThat(registry.createUnionType(STRING_TYPE, NUMBER_TYPE)).isSameInstanceAs(strNum);
    assertThat(numStr.toMaybeUnionType().getAlternates())
        .containsExactly(NUMBER_TYPE, STRING_TYPE)
        .inOrder();
    assertThat(strNum.toMaybeUnionType().getAlternates())
        .containsExactly(STRING_TYPE, NUMBER_TYPE)
        .inOrder();
  }

  @Test
  public void testLeastSupertypeEqualUnionsWithUnresolvedNamedTypePreservesThis() {
    NamedType named;
    UnionType uNamed;
    UnionType uUnk;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      named = registry.createNamedType(null, "tsickle_ts.Node", "t.js", 1, 0);
      uNamed = (UnionType) registry.createUnionType(VOID_TYPE, named);
      uUnk = (UnionType) registry.createUnionType(UNKNOWN_TYPE, VOID_TYPE);
    }

    Correspondence<JSType, JSType> isSameInstance =
        Correspondence.from(JSCompObjects::identical, "is same instance as");

    // UnionType.getLeastSupertype returns `this` when `this.equals(that)`.
    JSType joined = uNamed.getLeastSupertype(uUnk);
    assertThat(joined).isSameInstanceAs(uNamed);
    ImmutableList<JSType> joinedAlts = joined.toMaybeUnionType().getAlternates();
    assertThat(joinedAlts).comparingElementsUsing(isSameInstance).contains(named);
    assertThat(joinedAlts).comparingElementsUsing(isSameInstance).contains(VOID_TYPE);
    assertThat(joinedAlts).comparingElementsUsing(isSameInstance).doesNotContain(UNKNOWN_TYPE);

    JSType joinedRev = uUnk.getLeastSupertype(uNamed);
    assertThat(joinedRev).isSameInstanceAs(uUnk);
    ImmutableList<JSType> joinedRevAlts = joinedRev.toMaybeUnionType().getAlternates();
    assertThat(joinedRevAlts).comparingElementsUsing(isSameInstance).contains(UNKNOWN_TYPE);
    assertThat(joinedRevAlts).comparingElementsUsing(isSameInstance).contains(VOID_TYPE);

    UnionType uStrNum = (UnionType) registry.createUnionType(STRING_TYPE, NUMBER_TYPE);
    UnionType uNumStr = (UnionType) registry.createUnionType(NUMBER_TYPE, STRING_TYPE);
    JSType joinedOrdered = uStrNum.getLeastSupertype(uNumStr);
    assertThat(joinedOrdered).isSameInstanceAs(uStrNum);
    assertThat(joinedOrdered.toMaybeUnionType().getAlternates())
        .containsExactly(STRING_TYPE, NUMBER_TYPE)
        .inOrder();
  }
  @Test
  public void testMapTypesPreservesIdentityWhenUnchanged() {
    UnionType numOrStr = (UnionType) createUnionType(NUMBER_TYPE, STRING_TYPE);
    assertThat(numOrStr.restrictByNotNull()).isSameInstanceAs(numOrStr);
    assertThat(numOrStr.restrictByNotUndefined()).isSameInstanceAs(numOrStr);
    assertThat(numOrStr.restrictByNotNullOrUndefined()).isSameInstanceAs(numOrStr);
    assertThat(numOrStr.getRestrictedTypeGivenOutcome(Outcome.TRUE)).isSameInstanceAs(numOrStr);

    // Non-interned union: verify createUnionType allocates distinct instances, so identity
    // checks directly exercise JSTypeIterations.mapTypes rather than BuiltinTypeInterner.
    UnionType objUnion = (UnionType) createUnionType(ARRAY_TYPE, DATE_TYPE);
    assertThat(createUnionType(ARRAY_TYPE, DATE_TYPE)).isNotSameInstanceAs(objUnion);
    assertThat(objUnion.restrictByNotNull()).isSameInstanceAs(objUnion);
    assertThat(objUnion.restrictByNotUndefined()).isSameInstanceAs(objUnion);
    assertThat(objUnion.restrictByNotNullOrUndefined()).isSameInstanceAs(objUnion);
    assertThat(objUnion.getRestrictedTypeGivenOutcome(Outcome.TRUE)).isSameInstanceAs(objUnion);
    assertThat(objUnion.autobox()).isSameInstanceAs(objUnion);

    UnionType nullableNumOrStr = (UnionType) createUnionType(NUMBER_TYPE, STRING_TYPE, NULL_TYPE);
    assertType(nullableNumOrStr.restrictByNotNull()).isEqualTo(numOrStr);
  }

  @Test
  public void testGetRestrictedUnionPreservesIdentityWhenUnchanged() {
    UnionType numOrStr = (UnionType) createUnionType(NUMBER_TYPE, STRING_TYPE);
    assertThat(numOrStr.getRestrictedUnion(BOOLEAN_TYPE)).isSameInstanceAs(numOrStr);
    assertType(numOrStr.getRestrictedUnion(NUMBER_TYPE)).isEqualTo(STRING_TYPE);
    assertType(numOrStr.getRestrictedUnion(numOrStr)).isEqualTo(NO_TYPE);

    UnionType objUnion = (UnionType) createUnionType(ARRAY_TYPE, DATE_TYPE);
    assertThat(objUnion.getRestrictedUnion(BOOLEAN_TYPE)).isSameInstanceAs(objUnion);
  }

  @Test
  public void testGetTypesUnderComparisonsPreservesIdentityWhenUnchanged() {
    UnionType numOrStr = (UnionType) createUnionType(NUMBER_TYPE, STRING_TYPE);
    UnionType boolOrSym = (UnionType) createUnionType(BOOLEAN_TYPE, SYMBOL_TYPE);
    UnionType objUnion = (UnionType) createUnionType(ARRAY_TYPE, DATE_TYPE);

    TypePair eqUnknown = numOrStr.getTypesUnderEquality(UNKNOWN_TYPE);
    assertThat(eqUnknown.typeA).isSameInstanceAs(numOrStr);
    assertThat(eqUnknown.typeB).isSameInstanceAs(UNKNOWN_TYPE);

    TypePair objEqUnknown = objUnion.getTypesUnderEquality(UNKNOWN_TYPE);
    assertThat(objEqUnknown.typeA).isSameInstanceAs(objUnion);
    assertThat(objEqUnknown.typeB).isSameInstanceAs(UNKNOWN_TYPE);

    TypePair neqObj = numOrStr.getTypesUnderInequality(OBJECT_TYPE);
    assertThat(neqObj.typeA).isSameInstanceAs(numOrStr);
    assertThat(neqObj.typeB).isSameInstanceAs(OBJECT_TYPE);

    TypePair objNeqNum = objUnion.getTypesUnderInequality(NUMBER_TYPE);
    assertThat(objNeqNum.typeA).isSameInstanceAs(objUnion);
    assertThat(objNeqNum.typeB).isSameInstanceAs(NUMBER_TYPE);

    TypePair shallowNeqUnion = numOrStr.getTypesUnderShallowInequality(boolOrSym);
    assertThat(shallowNeqUnion.typeA).isSameInstanceAs(numOrStr);
    assertThat(shallowNeqUnion.typeB).isSameInstanceAs(boolOrSym);

    TypePair objShallowNeqUnion = objUnion.getTypesUnderShallowInequality(boolOrSym);
    assertThat(objShallowNeqUnion.typeA).isSameInstanceAs(objUnion);
    assertThat(objShallowNeqUnion.typeB).isSameInstanceAs(boolOrSym);

    TypePair eqDisjoint = numOrStr.getTypesUnderEquality(SYMBOL_TYPE);
    assertType(eqDisjoint.typeA).isEqualTo(NO_TYPE);
    assertType(eqDisjoint.typeB).isEqualTo(NO_TYPE);

    UnionType nullableNumOrStr = (UnionType) createUnionType(NUMBER_TYPE, STRING_TYPE, NULL_TYPE);
    TypePair shallowNeqNull = nullableNumOrStr.getTypesUnderShallowInequality(NULL_TYPE);
    assertType(shallowNeqNull.typeA).isEqualTo(numOrStr);
    assertThat(shallowNeqNull.typeB).isSameInstanceAs(NULL_TYPE);

    // No-op comparisons where one alternate matches `that` completely and another narrows `that`.
    UnionType numOrNull = (UnionType) createUnionType(NUMBER_TYPE, NULL_TYPE);
    UnionType nullOrVoid = (UnionType) createUnionType(NULL_TYPE, VOID_TYPE);
    TypePair shallowNeqSubsumed = numOrNull.getTypesUnderShallowInequality(nullOrVoid);
    assertThat(shallowNeqSubsumed.typeA).isSameInstanceAs(numOrNull);
    assertThat(shallowNeqSubsumed.typeB).isSameInstanceAs(nullOrVoid);

    TypePair neqSubsumed = numOrNull.getTypesUnderInequality(nullOrVoid);
    assertType(neqSubsumed.typeA).isEqualTo(NUMBER_TYPE);
    assertThat(neqSubsumed.typeB).isSameInstanceAs(nullOrVoid);

    UnionType arrOrNull = (UnionType) createUnionType(ARRAY_TYPE, NULL_TYPE);
    UnionType dateOrNull = (UnionType) createUnionType(DATE_TYPE, NULL_TYPE);
    TypePair objNullableShallowNeq = arrOrNull.getTypesUnderShallowInequality(dateOrNull);
    assertThat(objNullableShallowNeq.typeA).isSameInstanceAs(arrOrNull);
    assertThat(objNullableShallowNeq.typeB).isSameInstanceAs(dateOrNull);

    // Reversed alternate order where an earlier alternate narrows `that` before a later alternate
    // matches `that` completely.
    UnionType nullOrArr = (UnionType) createUnionType(NULL_TYPE, ARRAY_TYPE);
    TypePair reversedObjNullableShallowNeq = nullOrArr.getTypesUnderShallowInequality(dateOrNull);
    assertThat(reversedObjNullableShallowNeq.typeA).isSameInstanceAs(nullOrArr);
    assertThat(reversedObjNullableShallowNeq.typeB).isSameInstanceAs(dateOrNull);
  }

  @Test
  public void testCreateUnionMergesFunctionReturnTypes() {
    FunctionType fnBool = registry.createFunctionType(BOOLEAN_TYPE, BOOLEAN_TYPE);
    FunctionType fnStr = registry.createFunctionType(STRING_TYPE, BOOLEAN_TYPE);
    FunctionType fnNum = registry.createFunctionType(NUMBER_TYPE, BOOLEAN_TYPE);

    // Non-native (boolean|string) return in function union.
    JSType unionBs = createUnionType(fnBool, fnStr, NULL_TYPE);
    assertType(unionBs).toStringIsEqualTo("(function(boolean): (boolean|string)|null)");

    JSType unionBn = createUnionType(fnBool, fnNum, NULL_TYPE);
    assertType(unionBs).isNotEqualTo(unionBn);
    assertType(unionBs).isNotSubtypeOf(unionBn);

    // 3-way function union passed in (boolean, string, number) input order merges and sorts its
    // return type to (boolean|number|string).
    JSType unionThree = createUnionType(fnBool, fnStr, fnNum, NULL_TYPE);
    assertType(unionThree).toStringIsEqualTo("(function(boolean): (boolean|number|string)|null)");
  }

  @Test
  public void testGreatestSubtypeUnwrapsResolvedNamedUnion() {
    ObjectType baseA;
    ObjectType subA;
    ObjectType subB;
    NamedType namedUnion;

    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      FunctionType baseACtor =
          FunctionType.builder(registry).withName("GsbBaseA").forConstructor().build();
      baseA = baseACtor.getInstanceType();
      FunctionType subACtor =
          FunctionType.builder(registry).withName("GsbSubA").forConstructor().build();
      subACtor.setPrototypeBasedOn(baseA);
      subA = subACtor.getInstanceType();
      subB =
          FunctionType.builder(registry)
              .withName("GsbSubB")
              .forConstructor()
              .build()
              .getInstanceType();

      JSType subUnion = createUnionType(subA, subB);
      registry.declareType(null, "TypedefSubUnion", subUnion);
      namedUnion =
          NamedType.builder(registry, "TypedefSubUnion")
              .setResolutionKind(NamedType.ResolutionKind.TYPE_NAME)
              .setScope(EMPTY_SCOPE)
              .build();
    }

    // (GsbBaseA|string) ∧ NamedType(TypedefSubUnion=(GsbSubA|GsbSubB)) -> GsbSubA
    UnionType baseOrStr = (UnionType) createUnionType(baseA, STRING_TYPE);
    assertType(baseOrStr.getGreatestSubtype(namedUnion)).isEqualTo(subA);
  }

  @Test
  public void testGreatestSubtypeNumericEnumUnionWithObjectIsNoType() {
    ObjectType someCls;
    EnumElementType enumA;
    EnumElementType enumB;

    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      someCls =
          FunctionType.builder(registry)
              .withName("GsbSomeCls")
              .forConstructor()
              .build()
              .getInstanceType();
      enumA =
          EnumType.builder(registry)
              .setName("NumEnumA")
              .setElementType(NUMBER_TYPE)
              .build()
              .getElementsType();
      enumB =
          EnumType.builder(registry)
              .setName("NumEnumB")
              .setElementType(NUMBER_TYPE)
              .build()
              .getElementsType();
    }

    // (NumEnumA|NumEnumB) ∧ GsbSomeCls -> NoType (not NoObjectType)
    UnionType enumUnion = (UnionType) createUnionType(enumA, enumB);
    assertType(enumUnion.getGreatestSubtype(someCls)).isEqualTo(NO_TYPE);
  }

  @Test
  public void testLeastSupertypeUnresolvedUnionDoesNotDropUnknownReturnFunction() {
    FunctionType fnBool;
    FunctionType fnUnknown;
    JSType joined;
    JSType joinedReversed;
    JSType joinedWithFourth;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      fnBool =
          FunctionType.builder(registry)
              .withParameters(registry.createParameters(NUMBER_TYPE))
              .withReturnType(BOOLEAN_TYPE)
              .build();
      FunctionType fnStr =
          FunctionType.builder(registry)
              .withParameters(registry.createParameters(NUMBER_TYPE))
              .withReturnType(STRING_TYPE)
              .build();
      fnUnknown =
          FunctionType.builder(registry)
              .withParameters(registry.createParameters(NUMBER_TYPE))
              .withReturnType(UNKNOWN_TYPE)
              .build();
      FunctionType fnNum =
          FunctionType.builder(registry)
              .withParameters(registry.createParameters(NUMBER_TYPE))
              .withReturnType(NUMBER_TYPE)
              .build();

      JSType union = fnBool.getLeastSupertype(fnStr);
      joined = union.getLeastSupertype(fnUnknown);
      joinedReversed = fnUnknown.getLeastSupertype(union);
      joinedWithFourth = joined.getLeastSupertype(fnNum);
    }

    // Current behavior: UnionType.getLeastSupertype runs isSubtypeOf pre-resolution, so
    // `function(number): ?` is absorbed into `function(number): boolean` and dropped.
    assertType(joined.resolve(null)).toStringIsEqualTo("function(number): (boolean|string)");
    assertType(joinedReversed.resolve(null))
        .toStringIsEqualTo("function(number): (boolean|string)");
    assertType(joinedWithFourth.resolve(null))
        .toStringIsEqualTo("function(number): (boolean|number|string)");

    // Closed-epoch control: resolved unions continue taking the subtype-absorption fast path.
    assertType(createUnionType(NULL_TYPE, fnBool).getLeastSupertype(fnUnknown))
        .toStringIsEqualTo("(function(number): boolean|null)");
  }

  @Test
  public void testLeastSupertypeUnresolvedRecordWithForwardRefNotDropped() {
    JSType recStr = new RecordTypeBuilder(registry).addProperty("a", STRING_TYPE, null).build();
    JSType resolvedUnion = createUnionType(NUMBER_TYPE, recStr);

    JSType joinedUnresolvedUnion;
    JSType joinedResolvedUnion;
    JSType joinedUnresolvedWithResolvedThat;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      NamedType lateBool =
          NamedType.builder(registry, "LateBool")
              .setResolutionKind(NamedType.ResolutionKind.TYPE_NAME)
              .setScope(EMPTY_SCOPE)
              .build();
      JSType recStrUnresolved =
          new RecordTypeBuilder(registry).addProperty("a", STRING_TYPE, null).build();
      JSType recNumUnresolved =
          new RecordTypeBuilder(registry).addProperty("a", NUMBER_TYPE, null).build();
      JSType recLate = new RecordTypeBuilder(registry).addProperty("a", lateBool, null).build();

      joinedUnresolvedUnion =
          recStrUnresolved.getLeastSupertype(recNumUnresolved).getLeastSupertype(recLate);
      joinedResolvedUnion = resolvedUnion.getLeastSupertype(recLate);
      joinedUnresolvedWithResolvedThat =
          recNumUnresolved.getLeastSupertype(recLate).getLeastSupertype(recStr);

      registry.declareType(null, "LateBool", BOOLEAN_TYPE);
    }

    // Current behavior: pre-resolution `LateBool` acts as `?`, so `{a: LateBool}` is considered a
    // subtype of `{a: string}` (and vice versa) and an alternate is dropped before `LateBool`
    // resolves to `boolean`.
    assertType(joinedUnresolvedUnion).toStringIsEqualTo("({a: number}|{a: string})");
    assertType(joinedResolvedUnion).toStringIsEqualTo("(number|{a: string})");
    assertType(joinedUnresolvedWithResolvedThat).toStringIsEqualTo("({a: boolean}|{a: number})");
  }
}
