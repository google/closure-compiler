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

import com.google.common.collect.ImmutableSet;
import com.google.javascript.rhino.testing.BaseJSTypeTestCase;
import com.google.javascript.rhino.testing.MapBasedScope;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * Tests for EnumElementTypes.
 *
 * @author nicksantos@google.com (Nick Santos)
 */
@RunWith(JUnit4.class)
public class EnumElementTypeTest extends BaseJSTypeTestCase {
  @Test
  public void testSubtypeRelation() {
    EnumElementType typeA = this.createEnumType("typeA", NUMBER_TYPE).getElementsType();
    EnumElementType typeB = this.createEnumType("typeB", NUMBER_TYPE).getElementsType();

    assertThat(typeA.isSubtype(typeB)).isFalse();
    assertThat(typeB.isSubtype(typeA)).isFalse();

    assertThat(NUMBER_TYPE.isSubtypeOf(typeB)).isFalse();
    assertThat(NUMBER_TYPE.isSubtypeOf(typeA)).isFalse();

    assertThat(typeA.isSubtype(NUMBER_TYPE)).isTrue();
    assertThat(typeB.isSubtype(NUMBER_TYPE)).isTrue();
  }

  @Test
  public void testGetGreatestSubtype() {
    EnumElementType typeA =
        this.createEnumType("typeA", createUnionType(NUMBER_TYPE, STRING_TYPE)).getElementsType();

    JSType stringsOfA = typeA.getGreatestSubtype(STRING_TYPE);
    assertThat(stringsOfA.isEmptyType()).isFalse();
    assertThat(stringsOfA.toString()).isEqualTo("typeA<string>");
    assertThat(stringsOfA.isSubtypeOf(typeA)).isTrue();

    JSType numbersOfA = NUMBER_TYPE.getGreatestSubtype(typeA);
    assertThat(numbersOfA.isEmptyType()).isFalse();
    assertThat(numbersOfA.toString()).isEqualTo("typeA<number>");
    assertThat(numbersOfA.isSubtypeOf(typeA)).isTrue();
  }

  @Test
  public void testGetGreatestSubtype_twoEnumElementTypes() {
    EnumElementType typeA = this.createEnumType("typeA", NUMBER_TYPE).getElementsType();
    EnumElementType typeB = this.createEnumType("typeB", NUMBER_TYPE).getElementsType();

    JSType greatestSubtype = EnumElementType.getGreatestSubtype(typeA, typeB);

    assertType(greatestSubtype).isSubtypeOf(typeA);
    assertType(greatestSubtype).isSubtypeOf(typeB);
    assertType(greatestSubtype).isNotEqualTo(typeA);
    assertType(greatestSubtype).isNotEqualTo(typeB);

    assertType(typeA).isNotSubtypeOf(greatestSubtype);
    assertType(typeB).isNotSubtypeOf(greatestSubtype);
  }

  @Test
  public void testGetGreatestSubtype_twoEnumElementTypes_postResolution() {
    EnumElementType typeA = this.createEnumType("typeA", NUMBER_TYPE).getElementsType();
    EnumElementType typeB = this.createEnumType("typeB", NUMBER_TYPE).getElementsType();

    JSType greatestSubtype = EnumElementType.getGreatestSubtype(typeA, typeB);

    assertType(greatestSubtype).isSubtypeOf(typeA);
    assertType(greatestSubtype).isSubtypeOf(typeB);
    assertType(greatestSubtype).isNotEqualTo(typeA);
    assertType(greatestSubtype).isNotEqualTo(typeB);

    assertType(typeA).isNotSubtypeOf(greatestSubtype);
    assertType(typeB).isNotSubtypeOf(greatestSubtype);
  }

  @Test
  public void testEqualityOfEnumTypes_withSameReferenceName() {
    EnumType firstFoo = this.createEnumType("Foo", NUMBER_TYPE);
    EnumType secondFoo = this.createEnumType("Foo", NUMBER_TYPE);

    assertType(firstFoo).isNotEqualTo(secondFoo);
    assertType(firstFoo.getElementsType()).isNotEqualTo(secondFoo.getElementsType());
  }

  private EnumType createEnumType(String name, JSType elementType) {
    return EnumType.builder(registry).setName(name).setElementType(elementType).build();
  }

  @Test
  public void testEnumElementGetGreatestSubtypePreservesObjectSubtype() {
    ObjectType baseInst;
    ObjectType subInst;
    EnumElementType enumElem;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      baseInst =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("BaseElem")
              .build()
              .getInstanceType();
      subInst =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("SubElem")
              .withPrototypeBasedOn(baseInst)
              .build()
              .getInstanceType();
      JSType unionPrim = registry.createUnionType(baseInst, STRING_TYPE);
      enumElem = createEnumType("TouchEnum", unionPrim).getElementsType();
    }

    JSType meetLr = enumElem.getGreatestSubtype(subInst);
    JSType meetRl = subInst.getGreatestSubtype(enumElem);
    assertType(meetLr.toMaybeEnumElementType().getPrimitiveType()).isEqualTo(subInst);
    assertType(meetRl.toMaybeEnumElementType().getPrimitiveType()).isEqualTo(subInst);

    JSType meetBase = enumElem.getGreatestSubtype(baseInst);
    assertType(meetBase.toMaybeEnumElementType().getPrimitiveType()).isEqualTo(baseInst);

    JSType meetDisjoint = enumElem.getGreatestSubtype(NUMBER_TYPE);
    assertThat(meetDisjoint.isNoType()).isTrue();
  }

  @Test
  public void testResolveAllResolvesEnumElementWrappingUnresolvedNamedTypeInUnions() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter, ImmutableSet.of("Missing.T"));
    JSType nullType = reg.getNativeType(JSTypeNative.NULL_TYPE);
    JSType voidType = reg.getNativeType(JSTypeNative.VOID_TYPE);
    JSType numType = reg.getNativeType(JSTypeNative.NUMBER_TYPE);
    JSType strType = reg.getNativeType(JSTypeNative.STRING_TYPE);
    StaticTypedScope emptyScope = MapBasedScope.emptyScope();

    EnumType enumQ;
    EnumElementType elemQ;
    EnumType enumB;
    EnumElementType elemB;
    JSType uQVoid;
    JSType uQNull;
    JSType uBVoid;
    JSType uBNum;
    JSType uBStr;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      NamedType missingNamed = reg.createNamedType(emptyScope, "Missing.T", "logger.js", 1, 0);
      JSType nullableMissing = reg.createUnionType(missingNamed, nullType);

      enumQ = EnumType.builder(reg).setName("MissQ").setElementType(nullableMissing).build();
      elemQ = enumQ.getElementsType();

      enumB = EnumType.builder(reg).setName("MissB").setElementType(missingNamed).build();
      elemB = enumB.getElementsType();

      uQVoid = reg.createUnionType(elemQ, voidType);
      uQNull = reg.createUnionType(elemQ, nullType);
      uBVoid = reg.createUnionType(elemB, voidType);
      uBNum = reg.createUnionType(elemB, numType);
      uBStr = reg.createUnionType(elemB, strType);
    }

    assertThat(elemQ.isResolved()).isTrue();
    assertThat(elemB.isResolved()).isTrue();
    assertThat(enumQ.isResolved()).isTrue();
    assertThat(enumB.isResolved()).isTrue();

    // Every union must preserve its EnumElementType alternate rather than collapsing to
    // undefined/null/number/string.
    assertThat(uQVoid.resolve(errorReporter).toMaybeUnionType().getAlternates())
        .containsExactly(elemQ, voidType);
    assertThat(uQNull.resolve(errorReporter).toMaybeUnionType().getAlternates())
        .containsExactly(elemQ, nullType);
    assertThat(uBVoid.resolve(errorReporter).toMaybeUnionType().getAlternates())
        .containsExactly(elemB, voidType);
    assertThat(uBNum.resolve(errorReporter).toMaybeUnionType().getAlternates())
        .containsExactly(elemB, numType);
    assertThat(uBStr.resolve(errorReporter).toMaybeUnionType().getAlternates())
        .containsExactly(elemB, strType);

    // Constructing an EnumType under a closed resolver with a UnionType element resolves cleanly.
    JSType closedUnion = reg.createUnionType(numType, strType, nullType);
    EnumType closedEnum =
        EnumType.builder(reg).setName("ClosedUnionEnum").setElementType(closedUnion).build();
    EnumElementType closedElem = closedEnum.getElementsType();
    assertThat(closedElem.isResolved()).isTrue();
    assertThat(closedElem.getPrimitiveType().toString()).isEqualTo("(null|number|string)");
  }

  @Test
  public void testEnumElementImplicitPrototypeAndSubtyping() {
    EnumElementType en = createEnumType("EN", NUMBER_TYPE).getElementsType();
    EnumElementType eo = createEnumType("EO", OBJECT_TYPE).getElementsType();

    // EnumElementType is not a ProxyObjectType and has null implicit prototype, so Object is not
    // on the implicit prototype chain of either EN<number> or EO<Object>, and EO<Object> is not
    // on the implicit prototype chain of Object.
    assertThat(en.getImplicitPrototype()).isNull();
    assertThat(eo.getImplicitPrototype()).isNull();
    assertThat(OBJECT_TYPE.isImplicitPrototypeOf(en)).isFalse();
    assertThat(OBJECT_TYPE.isImplicitPrototypeOf(eo)).isFalse();
    assertThat(eo.isImplicitPrototypeOf(OBJECT_TYPE)).isFalse();

    assertType(en).isNotSubtypeOf(OBJECT_TYPE);
    // EO<Object> <: Object still holds via primitiveType <: Object, while non-structural Object
    // is not a subtype of EO<Object>.
    assertType(eo).isSubtypeOf(OBJECT_TYPE);
    assertType(OBJECT_TYPE).isNotSubtypeOf(eo);
  }
}
