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
import static com.google.javascript.rhino.testing.MapBasedScope.emptyScope;
import static com.google.javascript.rhino.testing.TypeSubject.assertType;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.testing.EqualsTester;
import com.google.javascript.rhino.ErrorReporter;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.JSTypeExpression;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.StaticScope;
import com.google.javascript.rhino.Token;
import com.google.javascript.rhino.jstype.NamedType.ResolutionKind;
import com.google.javascript.rhino.testing.AbstractStaticScope;
import com.google.javascript.rhino.testing.BaseJSTypeTestCase;
import com.google.javascript.rhino.testing.MapBasedScope;
import org.jspecify.annotations.Nullable;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class NamedTypeTest extends BaseJSTypeTestCase {

  private FunctionType fooCtorType; // The type of the constructor of "Foo".
  private ObjectType fooType; // A realized type with the canonical name "Foo".

  @Before
  public void setUp() throws Exception {
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      this.fooCtorType = FunctionType.builder(registry).forConstructor().withName("Foo").build();
      this.fooType = fooCtorType.getInstanceType();
    }
  }

  @Test
  public void testResolutionPropagatesNamedTypePropertiesToResolvedType() {
    // Given
    StaticTypedScope fooToFooScope = new MapBasedScope(ImmutableMap.of("Foo", fooCtorType));
    NamedType namedFooType;
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      namedFooType = namedTypeBuilder("Foo").setScope(fooToFooScope).build();

      namedFooType.defineDeclaredProperty("myProperty", NUMBER_TYPE, null);

      // The property should not be typed yet.
      assertTypeNotEquals(NUMBER_TYPE, fooType.getPropertyType("myProperty"));
    }

    // Then
    assertTypeEquals(NUMBER_TYPE, fooType.getPropertyType("myProperty"));
  }

  @Test
  public void testStateOfForwardDeclaredType_Unresolved() {
    resetRegistryWithForwardDeclaredName("forwardDeclared");

    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      // Given
      NamedType type = namedTypeBuilder("forwardDeclared").build();

      // Then
      assertThat(type.isResolved()).isFalse();
      assertThat(type.isEmptyType()).isFalse();
      assertTypeNotEquals(UNKNOWN_TYPE, type);
      assertTypeEquals(UNKNOWN_TYPE, type.getReferencedType());
    }
  }

  @Test
  public void testStateOfForwardDeclaredType_UnsuccesfullyResolved() {
    resetRegistryWithForwardDeclaredName("forwardDeclared");

    // Given
    NamedType type = namedTypeBuilder("forwardDeclared").build();

    // Then
    assertThat(type.isUnsuccessfullyResolved()).isTrue();
    assertThat(type.isUnknownType()).isFalse();
  }

  @Test
  public void testStateOfForwardDeclaredType_SuccessfullyResolved() {
    // Given
    StaticTypedScope fooToFooScope = new MapBasedScope(ImmutableMap.of("Foo", fooCtorType));
    NamedType namedFooType = namedTypeBuilder("Foo").setScope(fooToFooScope).build();

    // When
    namedFooType.resolve(ErrorReporter.NULL_INSTANCE);

    // Then
    assertThat(namedFooType.isSuccessfullyResolved()).isTrue();
    assertTypeEquals(namedFooType, fooType);
  }

  @Test
  @SuppressWarnings({"MustBeClosedChecker"})
  public void testEquality() {
    // Given
    ObjectType barType = createNominalType("Bar"/* resolve= */ );
    FunctionType anonType = FunctionType.builder(registry).build();

    JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition();

    NamedType.Builder namedFooBuilder = namedTypeBuilder("Foo");
    NamedType namedFooUnsuccessfullyResolved =
        forceResolutionWith(new NoResolvedType(registry, "Foo", null), namedFooBuilder);
    NamedType namedFooResolvedToFoo = forceResolutionWith(fooType, namedFooBuilder);
    NamedType namedFooResolvedToAnon = forceResolutionWith(anonType, namedFooBuilder);
    NamedType namedFooResolvedToBar = forceResolutionWith(barType, namedFooBuilder);

    NamedType.Builder namedBarBuilder = namedTypeBuilder("Bar");
    NamedType namedBarUnsuccessfullyResolved =
        forceResolutionWith(new NoResolvedType(registry, "Bar", null), namedBarBuilder);
    NamedType namedBarResolvedToFoo = forceResolutionWith(fooType, namedBarBuilder);
    NamedType namedBarResolvedToAnon = forceResolutionWith(anonType, namedBarBuilder);
    NamedType namedBarResolvedToBar = forceResolutionWith(barType, namedBarBuilder);

    closer.close();

    // Then
    new EqualsTester()
        .addEqualityGroup(fooType, namedFooResolvedToFoo, namedBarResolvedToFoo)
        .addEqualityGroup(barType, namedFooResolvedToBar, namedBarResolvedToBar)
        .addEqualityGroup(anonType, namedFooResolvedToAnon, namedBarResolvedToAnon)
        .addEqualityGroup(namedFooUnsuccessfullyResolved)
        .addEqualityGroup(namedBarUnsuccessfullyResolved)
        // TODO(b/112425334): Either re-enable this equality group or remove the NO_RESOLVED_TYPE
        // from the typesystem.
        // .addEqualityGroup(NO_RESOLVED_TYPE)
        .testEquals();
  }

  @Test
  @SuppressWarnings({"MustBeClosedChecker"})
  public void testEqualityOfTypesWithSameReferenceName_postResolution() {
    // Given
    ObjectType barTypeA = createNominalType("Bar");
    ObjectType barTypeB = createNominalType("Bar");
    FunctionType anonType = FunctionType.builder(registry).build();

    JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition();

    NamedType.Builder namedFooBuilder = NamedType.builder(registry, "Foo");
    NamedType namedFooUnsuccessfullyResolved =
        forceResolutionWith(new NoResolvedType(registry, "Foo", null), namedFooBuilder);
    NamedType namedFooResolvedToFoo = forceResolutionWith(fooType, namedFooBuilder);
    NamedType namedFooResolvedToAnon = forceResolutionWith(anonType, namedFooBuilder);
    NamedType namedFooResolvedToBarA = forceResolutionWith(barTypeA, namedFooBuilder);
    NamedType namedFooResolvedToBarB = forceResolutionWith(barTypeB, namedFooBuilder);
    NamedType namedFooResolvedToNumber = forceResolutionWith(NUMBER_TYPE, namedFooBuilder);
    NamedType namedFooResolvedToString = forceResolutionWith(STRING_TYPE, namedFooBuilder);

    NamedType.Builder namedBarBuilder = NamedType.builder(registry, "Bar");
    NamedType namedBarUnsuccessfullyResolved =
        forceResolutionWith(new NoResolvedType(registry, "Bar", null), namedBarBuilder);
    NamedType namedBarResolvedToFoo = forceResolutionWith(fooType, namedBarBuilder);
    NamedType namedBarResolvedToAnon = forceResolutionWith(anonType, namedBarBuilder);
    NamedType namedBarResolvedToBarA = forceResolutionWith(barTypeA, namedBarBuilder);
    NamedType namedBarResolvedToBarB = forceResolutionWith(barTypeB, namedBarBuilder);
    NamedType namedBarResolvedToNumber = forceResolutionWith(NUMBER_TYPE, namedBarBuilder);
    NamedType namedBarResolvedToString = forceResolutionWith(STRING_TYPE, namedBarBuilder);

    closer.close();

    // Then
    new EqualsTester()
        .addEqualityGroup(fooType, namedFooResolvedToFoo, namedBarResolvedToFoo)
        .addEqualityGroup(barTypeA, namedFooResolvedToBarA, namedBarResolvedToBarA)
        .addEqualityGroup(barTypeB, namedFooResolvedToBarB, namedBarResolvedToBarB)
        .addEqualityGroup(anonType, namedFooResolvedToAnon, namedBarResolvedToAnon)
        .addEqualityGroup(NUMBER_TYPE, namedFooResolvedToNumber, namedBarResolvedToNumber)
        .addEqualityGroup(STRING_TYPE, namedFooResolvedToString, namedBarResolvedToString)
        .addEqualityGroup(namedFooUnsuccessfullyResolved)
        .addEqualityGroup(namedBarUnsuccessfullyResolved)
        // TODO(b/112425334): Either re-enable this equality group or remove the NO_RESOLVED_TYPE
        // from the typesystem.
        // .addEqualityGroup(NO_RESOLVED_TYPE)
        .testEquals();
  }

  @Test
  public void testForwardDeclaredNamedType() {
    this.errorReporter.expectAllWarnings("Bad type annotation. Unknown type Unresolvable");
    NamedType a = namedTypeBuilder("Unresolvable").build();

    assertTypeEquals(UNKNOWN_TYPE, a.getLeastSupertype(UNKNOWN_TYPE));
    assertTypeEquals(CHECKED_UNKNOWN_TYPE, a.getLeastSupertype(CHECKED_UNKNOWN_TYPE));
    assertTypeEquals(UNKNOWN_TYPE, UNKNOWN_TYPE.getLeastSupertype(a));
    assertTypeEquals(CHECKED_UNKNOWN_TYPE, CHECKED_UNKNOWN_TYPE.getLeastSupertype(a));
  }

  @Test
  public void testActiveXObjectResolve() {
    NamedType activeXObject;
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      MapBasedScope scope = new MapBasedScope(ImmutableMap.of("ActiveXObject", NO_OBJECT_TYPE));
      activeXObject = namedTypeBuilder("ActiveXObject").setScope(scope).build();

      assertThat(activeXObject.toString()).isEqualTo("ActiveXObject");
    }
    assertThat(activeXObject.toString()).isEqualTo("NoObject");
    assertTypeEquals(NO_OBJECT_TYPE, activeXObject.getReferencedType());
  }

  @Test
  public void testResolveToGoogModule() {
    registry.registerNonLegacyClosureNamespace("mod.Foo", null, fooCtorType);
    NamedType modDotFoo = namedTypeBuilder("mod.Foo").build();

    modDotFoo.resolve(ErrorReporter.NULL_INSTANCE);
    assertTypeEquals(fooType, modDotFoo.getReferencedType());
  }

  @Test
  public void testResolveToPropertyOnGoogModule() {
    JSType exportsType = registry.createRecordType(ImmutableMap.of("Foo", fooCtorType));
    registry.registerNonLegacyClosureNamespace("mod.Bar", null, exportsType);
    NamedType modBarFoo = namedTypeBuilder("mod.Bar.Foo").build();

    modBarFoo.resolve(ErrorReporter.NULL_INSTANCE);
    assertTypeEquals(fooType, modBarFoo.getReferencedType());
  }

  @Test
  public void testResolveToGoogModule_failsIfLegacyNamespaceIsLongerPrefix() {
    errorReporter.expectAllWarnings("Bad type annotation. Unknown type mod.Bar.Foo");
    NamedType modDotFoo;
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      JSType exportsType = registry.createRecordType(ImmutableMap.of("Foo", fooCtorType));
      registry.registerNonLegacyClosureNamespace("mod.Bar", null, exportsType);
      modDotFoo = namedTypeBuilder("mod.Bar.Foo").build();
      registry.registerLegacyClosureNamespace("mod.Bar.Foo");
    }

    assertType(modDotFoo.getReferencedType()).isUnknown();
  }

  @Test
  public void testResolveToGoogModule_usesLongestModulePrefix() {
    ObjectType barType = createNominalType("Bar"/* resolve= */ );
    registry.registerNonLegacyClosureNamespace(
        "mod.Foo", null, registry.createRecordType(ImmutableMap.of("Bar", fooCtorType)));
    registry.registerNonLegacyClosureNamespace("mod.Foo.Bar", null, barType.getConstructor());
    MapBasedScope scope = new MapBasedScope(ImmutableMap.of());
    NamedType modDotFoo = namedTypeBuilder("mod.Foo.Bar").setScope(scope).build();

    modDotFoo.resolve(ErrorReporter.NULL_INSTANCE);
    assertTypeEquals(barType, modDotFoo.getReferencedType());
  }

  @Test
  public void testReferenceGoogModuleByType_resolvesToModuleRatherThanRegistryType() {
    // Note: this logic was put in place to mimic the semantics of type resolution when
    // modules are rewritten before typechecking.
    registry.registerNonLegacyClosureNamespace("mod.Foo", null, fooCtorType);
    MapBasedScope scope = new MapBasedScope(ImmutableMap.of());
    NamedType modDotFoo = namedTypeBuilder("mod.Foo").setScope(scope).build();
    registry.declareType(scope, "mod.Foo", createNominalType("other.mod.Foo"));

    assertTypeEquals(fooType, modDotFoo.getReferencedType());
  }

  @Test
  public void testGetBangType_onUnresolvedType() {
    JSType barNonNull;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      NamedType barType = namedTypeBuilder("Bar").build();

      barNonNull = barType.getBangType();
      assertThat(barNonNull.isResolved()).isFalse();

      registry.declareType(null, "Bar", registry.createUnionType(fooType, NULL_TYPE));
    }

    assertType(barNonNull).toStringIsEqualTo("Foo");
  }

  @Test
  public void testGetBangType_onResolvedType() {
    NamedType barType;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      barType = namedTypeBuilder("Bar").build();
      registry.declareType(null, "Bar", registry.createUnionType(fooType, NULL_TYPE));
    }

    JSType barNonNull = barType.getBangType();
    assertType(barNonNull).toStringIsEqualTo("Foo");
  }

  @Test
  public void testBuilderForTypeof_emitsUnrecognizedTypeError() {
    NamedType.Builder typeofFooBuilder = NamedType.builder(registry, "typeof Foo")
        .setScope(emptyScope())
        .setResolutionKind(ResolutionKind.TYPEOF);

    assertType(typeofFooBuilder.build()).isUnknown();
    errorReporter.expectAllWarnings(
        "Missing type for `typeof` value. The value must be declared and const.");
  }

  @Test
  public void testBuilderForTypeof_yieldsNoResolvedTypeWithForwardDeclaredName() {
    resetRegistryWithForwardDeclaredName("Foo");

    NamedType.Builder typeofFooBuilder = NamedType
        .builder(registry, "typeof Foo")
        .setScope(emptyScope())
        .setResolutionKind(ResolutionKind.TYPEOF);

    assertType(typeofFooBuilder.build()).isNoResolvedType("typeof Foo");
  }

  @Test
  public void testBuilderForTypeof_requiresReferenceToStartWithTypeof() {
    NamedType.Builder typeofFooBuilder = NamedType.builder(registry, "Foo")
        .setScope(emptyScope())
        .setResolutionKind(ResolutionKind.TYPEOF);

    assertThrows(Exception.class, typeofFooBuilder::build);
  }

  private static NamedType forceResolutionWith(JSType type, NamedType.Builder proxy) {
    return proxy.setReferencedType(type).setResolutionKind(ResolutionKind.NONE).build();
  }

  private ObjectType createNominalType(String name) {
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      FunctionType ctorType =
          FunctionType.builder(registry).forConstructor().withName(name).build();
      return ctorType.getInstanceType();
    }
  }

  private NamedType.Builder namedTypeBuilder(String name) {
    return NamedType.builder(registry, name)
        .setResolutionKind(ResolutionKind.TYPE_NAME)
        .setScope(emptyScope())
        .setErrorReportingLocation("source", 1, 0);
  }

  @Test
  public void testNamedTypeTemplatizedResolutionAndResolutionKindNoneUnwrap() {
    TemplateType tplK = registry.createTemplateType("K");
    ObjectType boxInst;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      FunctionType boxCtor =
          registry.createConstructorType(
              "GenericBox", null, null, null, ImmutableList.of(tplK), false);
      boxInst = boxCtor.getInstanceType();
    }
    TemplatizedType alreadyTemplatized = registry.createTemplatizedType(boxInst, NUMBER_TYPE);

    NamedType rawApplied;
    NamedType alreadyApplied;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      rawApplied =
          namedTypeBuilder("RawBoxAlias")
              .setTemplateTypes(ImmutableList.of(STRING_TYPE, NUMBER_TYPE))
              .build();
      alreadyApplied =
          namedTypeBuilder("NumBoxAlias").setTemplateTypes(ImmutableList.of(STRING_TYPE)).build();
      registry.declareType(null, "RawBoxAlias", boxInst);
      registry.declareType(null, "NumBoxAlias", alreadyTemplatized);
    }

    assertThat(rawApplied.toString()).isEqualTo("GenericBox<string>");
    assertThat(alreadyApplied.toString()).isEqualTo("GenericBox<number>");

    JSType record = registry.createRecordType(ImmutableMap.of("ExportedFoo", fooCtorType));
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      NamedType wrapper =
          NamedType.builder(registry, "typeof RawNs")
              .setResolutionKind(ResolutionKind.NONE)
              .setReferencedType(record)
              .build();
      assertThat(wrapper.isResolved()).isFalse();
      Node defNode = IR.empty();
      registry.registerNonLegacyClosureNamespace("test.ns", defNode, wrapper);
      JSType resolvedProp = registry.resolveViaClosureNamespace("test.ns.ExportedFoo");
      assertThat(resolvedProp).isNotNull();
      assertType(resolvedProp).isEqualTo(fooType);
    }
  }

  @Test
  public void testNamedTypeResolvesClosureNamespaceTypedefExportBeforeSlotType() {
    Node defNode = IR.empty();
    JSType typedefRecord = registry.createRecordType(ImmutableMap.of("requestId", STRING_TYPE));
    defNode.setTypedefTypeProp(typedefRecord);
    registry.registerNonLegacyClosureNamespace("af.data.MutateRequest", defNode, VOID_TYPE);

    NamedType namedBang;
    JSType bangJs;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      namedBang = namedTypeBuilder("af.data.MutateRequest").setScope(emptyScope()).build();
      bangJs = namedBang.getBangType();
    }

    assertType(namedBang.getReferencedType()).isEqualTo(typedefRecord);
    assertThat(bangJs.isNoType()).isFalse();
  }

  @Test
  public void testNamedResolveResultBooleanOutcomesAndNullScope() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter, ImmutableSet.of("tsickle.Node"));
    StaticTypedScope scope = MapBasedScope.emptyScope();

    NamedType fwd;
    NamedType strTd;
    NamedType noScopeNt;
    NamedType noneKindNt;
    ObjectType propOwner;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      JSType nullableStr = reg.createNullableType(reg.getNativeType(JSTypeNative.STRING_TYPE));
      reg.declareType(null, "NullableStr", nullableStr);

      fwd = (NamedType) reg.createNamedType(scope, "tsickle.Node", "ts.js", 1, 0);
      strTd = (NamedType) reg.createNamedType(scope, "NullableStr", "ts.js", 2, 0);
      noScopeNt =
          NamedType.builder(reg, "NoScopeRef").setResolutionKind(ResolutionKind.TYPE_NAME).build();
      noneKindNt =
          NamedType.builder(reg, "typeof ns")
              .setResolutionKind(ResolutionKind.NONE)
              .setReferencedType(reg.getNativeType(JSTypeNative.OBJECT_TYPE))
              .build();

      FunctionType ownerCtor = FunctionType.builder(reg).forConstructor().withName("Owner").build();
      propOwner = ownerCtor.getInstanceType();
      assertThat(propOwner.defineDeclaredProperty("a", fwd, null)).isTrue();
      assertThat(propOwner.defineDeclaredProperty("b", fwd, null)).isTrue();
      assertThat(propOwner.defineDeclaredProperty("noScope", noScopeNt, null)).isTrue();
    }

    JSType resFwd1 = fwd.resolve(errorReporter);
    JSType resFwd2 = fwd.resolve(errorReporter);
    assertThat(resFwd1).isSameInstanceAs(resFwd2);
    assertThat(resFwd1.isNoResolvedType()).isTrue();
    assertThat(resFwd1.getPossibleToBooleanOutcomes()).isEqualTo(BooleanLiteralSet.BOTH);
    assertThat(propOwner.findPropertyType("a")).isSameInstanceAs(resFwd1);
    assertThat(propOwner.findPropertyType("b")).isSameInstanceAs(resFwd1);

    JSType resTd = strTd.resolve(errorReporter);
    assertThat(resTd.getPossibleToBooleanOutcomes()).isEqualTo(BooleanLiteralSet.BOTH);

    assertThat(noScopeNt.resolve(errorReporter)).isSameInstanceAs(noScopeNt);
    assertThat(propOwner.findPropertyType("noScope")).isSameInstanceAs(noScopeNt);
    assertThat(noScopeNt.getPossibleToBooleanOutcomes()).isEqualTo(BooleanLiteralSet.TRUE);
    assertThat(noneKindNt.resolve(errorReporter)).isSameInstanceAs(noneKindNt);
  }

  @Test
  public void testEvaluateAndResolveBangCastOfForwardDeclaredTypePreservesNoResolvedType() {
    resetRegistryWithForwardDeclaredName("SVGElement");

    Node bangNode = new Node(Token.BANG, IR.string("SVGElement"));
    JSTypeExpression expr = new JSTypeExpression(bangNode, "svg.js");

    JSType evaluated = expr.evaluate(emptyScope(), registry);
    JSType resolved = evaluated.resolve(errorReporter);
    assertThat(resolved.isUnknownType()).isFalse();
    assertThat(resolved.isNoResolvedType()).isTrue();
    assertThat(resolved.getDisplayName()).isEqualTo("SVGElement");
    assertThat(resolved).isInstanceOf(NoResolvedType.class);

    // Direct resolve on an already-resolved forward-declared NamedType also preserves the
    // NoResolvedType instance rather than collapsing to UnknownType.
    NamedType named = namedTypeBuilder("SVGElement").setScope(emptyScope()).build();
    JSType resolvedDirect = named.resolve(errorReporter);
    assertThat(resolvedDirect.isUnknownType()).isFalse();
    assertThat(resolvedDirect.isNoResolvedType()).isTrue();
    assertThat(resolvedDirect.getDisplayName()).isEqualTo("SVGElement");
    assertThat(resolvedDirect).isInstanceOf(NoResolvedType.class);
  }

  @Test
  public void testForwardReferencedTypedefAliasToNoResolvedTypePropagatesIsNoResolved() {
    JSTypeRegistry reg =
        new JSTypeRegistry(
            errorReporter,
            ImmutableSet.of(
                "app.view.ViewManager.TimingData", "app.view.NavigationServices.TimingData"));

    JSType paramBang;
    JSType rhsBang;
    FunctionType fnType;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      NamedType paramRaw =
          NamedType.builder(reg, "app.view.ViewManager.TimingData")
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setScope(emptyScope())
              .setErrorReportingLocation("source", 1, 0)
              .build();
      paramBang = paramRaw.getBangType();

      NamedType rhsRaw =
          NamedType.builder(reg, "app.view.NavigationServices.TimingData")
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setScope(emptyScope())
              .setErrorReportingLocation("source", 1, 0)
              .build();
      rhsBang = rhsRaw.getBangType();
      reg.declareType(null, "app.view.ViewManager.TimingData", rhsBang);

      fnType = FunctionType.builder(reg).withParameters(reg.createParameters(paramBang)).build();
    }

    // Parameter slot remains the original NamedType, now marked isNoResolvedType() == true with
    // its own display name.
    JSType keptParam = fnType.getParameters().get(0).getJSType();
    assertThat(keptParam).isSameInstanceAs(paramBang);
    assertThat(paramBang.isNoResolvedType()).isTrue();
    assertThat(paramBang.getDisplayName()).isEqualTo("app.view.ViewManager.TimingData");
    assertThat(rhsBang.isNoResolvedType()).isTrue();
    assertThat(rhsBang.getDisplayName()).isEqualTo("app.view.NavigationServices.TimingData");

    // Resolving paramBang or reading its referenced type yields the underlying target
    // NoResolvedType.
    JSType resolvedTarget = paramBang.resolve(errorReporter);
    assertThat(resolvedTarget.isNoResolvedType()).isTrue();
    assertThat(resolvedTarget.getDisplayName()).isEqualTo("app.view.NavigationServices.TimingData");

    JSType referenced = paramBang.toMaybeNamedType().getReferencedType();
    assertThat(referenced.isNoResolvedType()).isTrue();
    assertThat(referenced.getDisplayName()).isEqualTo("app.view.NavigationServices.TimingData");
  }

  @Test
  public void testForwardReferencedTemplatizedNamedTypeResolvesCompositeTemplateValues() {
    TemplateType tplO;
    TemplateType tplT;
    ObjectType eventInst;
    ObjectType myEventInst;
    NamedType directRef;
    NamedType fwdArgRef;
    try (JSTypeResolver.Closer closer = registry.getResolver().openForDefinition()) {
      // class Event<E> {}
      TemplateType tplE = registry.createTemplateType("E");
      FunctionType eventCtor =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Event")
              .withTemplateKeys(ImmutableList.of(tplE))
              .build();
      eventInst = eventCtor.getInstanceType();

      // class Observable<O> {}
      tplO = registry.createTemplateType("O");
      FunctionType obsCtor =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("Observable")
              .withTemplateKeys(ImmutableList.of(tplO))
              .build();
      ObjectType obsInst = obsCtor.getInstanceType();

      // class MyEvent {}
      myEventInst =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("MyEvent")
              .build()
              .getInstanceType();

      // Forward reference 1: EventObservable<MyEvent> (concrete type argument).
      directRef =
          namedTypeBuilder("EventObservable")
              .setScope(emptyScope())
              .setTemplateTypes(ImmutableList.of(myEventInst))
              .build();

      // Forward reference 2: EventObservable<FwdMyEvent> (forward-referenced type argument).
      NamedType fwdArg = namedTypeBuilder("FwdMyEvent").setScope(emptyScope()).build();
      fwdArgRef =
          namedTypeBuilder("EventObservable")
              .setScope(emptyScope())
              .setTemplateTypes(ImmutableList.of(fwdArg))
              .build();

      // Define class EventObservable<T> extends Observable<Event<T>> {} after both forward
      // references were created.
      tplT = registry.createTemplateType("T");
      TemplatizedType eventOfT = registry.createTemplatizedType(eventInst, tplT);
      TemplatizedType obsOfEventT = registry.createTemplatizedType(obsInst, eventOfT);
      TemplateTypeMap eventObsMap =
          obsOfEventT
              .getTemplateTypeMap()
              .copyWithExtension(ImmutableList.of(tplT), ImmutableList.of());
      FunctionType eventObsCtor =
          FunctionType.builder(registry)
              .forConstructor()
              .withName("EventObservable")
              .setTemplateTypeMap(eventObsMap)
              .setTemplateParamCount(1)
              .build();
      ObjectType eventObsInst = eventObsCtor.getInstanceType();

      assertThat(registry.declareType(null, "EventObservable", eventObsInst)).isTrue();
      assertThat(registry.declareType(null, "FwdMyEvent", myEventInst)).isTrue();
    }

    for (NamedType ref : ImmutableList.of(directRef, fwdArgRef)) {
      JSType resolved = ref.resolve(errorReporter);
      assertThat(resolved.isTemplatizedType()).isTrue();
      TemplateTypeMap map = resolved.getTemplateTypeMap();
      assertType(map.getResolvedTemplateType(tplT)).isEqualTo(myEventInst);

      JSType resolvedO = map.getResolvedTemplateType(tplO);
      assertThat(resolvedO.hasAnyTemplateTypes()).isFalse();
      assertThat(resolvedO.isTemplatizedType()).isTrue();
      TemplatizedType oTmpl = resolvedO.toMaybeTemplatizedType();
      assertType(oTmpl.getReferencedType()).isEqualTo(eventInst);
      assertThat(oTmpl.getTemplateTypes()).containsExactly(myEventInst);
    }
  }

  @Test
  public void testDistinctScopeSameReferenceNameNoFalseCycle() {
    JSTypeRegistry reg = new JSTypeRegistry(errorReporter);

    StaticTypedScope globalMod = createModuleScope(IR.empty(), null, ImmutableSet.of());
    ImmutableSet<String> localNames = ImmutableSet.of("tsickle_markdown_1", "tsickle_enum_1");
    StaticTypedScope ctxMod = createModuleScope(IR.empty(), globalMod, localNames);
    StaticTypedScope dirMod = createModuleScope(IR.empty(), globalMod, localNames);

    String aliasName = "tsickle_markdown_1.MarkdownRendererOptions";
    ObjectType commonOpts;
    JSType dirParam;
    JSType ctxTypedef;
    NamedType dirEnumRef;
    EnumElementType ctxEnumElem;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      commonOpts =
          FunctionType.builder(reg)
              .forInterface()
              .withName("MarkdownRendererOptions")
              .build()
              .getInstanceType();

      // `directives/markdown` creates its NamedType FIRST so it resolves before `context/markdown`.
      NamedType dirParamRaw =
          NamedType.builder(reg, aliasName)
              .setScope(dirMod)
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setErrorReportingLocation("directives.js", 1, 0)
              .build();
      dirParam = dirParamRaw.getBangType();

      // `context/markdown` defines `@typedef {!tsickle_markdown_1.MarkdownRendererOptions}`.
      NamedType ctxTypedefRaw =
          NamedType.builder(reg, aliasName)
              .setScope(ctxMod)
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setErrorReportingLocation("context.js", 1, 0)
              .build();
      ctxTypedef = ctxTypedefRaw.getBangType();

      assertThat(reg.declareType(ctxMod, aliasName, commonOpts)).isTrue();
      assertThat(reg.declareType(dirMod, aliasName, ctxTypedef)).isTrue();

      // Distinct-scope EnumElementType wrapping a NamedType with the same local alias name must
      // likewise not fire a false cycle warning when referenced from another scope.
      String enumAlias = "tsickle_enum_1.Mode";
      JSType numType = reg.getNativeType(JSTypeNative.NUMBER_TYPE);
      dirEnumRef =
          NamedType.builder(reg, enumAlias)
              .setScope(dirMod)
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setErrorReportingLocation("directives.js", 2, 0)
              .build();
      NamedType ctxEnumPrim =
          NamedType.builder(reg, enumAlias)
              .setScope(ctxMod)
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setErrorReportingLocation("context.js", 2, 0)
              .build();
      ctxEnumElem =
          EnumType.builder(reg)
              .setName("CtxMode")
              .setElementType(ctxEnumPrim)
              .build()
              .getElementsType();
      assertThat(reg.declareType(ctxMod, enumAlias, numType)).isTrue();
      assertThat(reg.declareType(dirMod, enumAlias, ctxEnumElem)).isTrue();
    }

    errorReporter.verifyHasEncounteredAllWarningsAndErrors();
    assertThat(ctxTypedef.resolve(errorReporter)).isSameInstanceAs(commonOpts);
    assertThat(dirParam.resolve(errorReporter)).isSameInstanceAs(commonOpts);
    assertThat(dirParam.isUnknownType()).isFalse();
    assertThat(dirEnumRef.resolve(errorReporter)).isSameInstanceAs(ctxEnumElem);
    assertThat(dirEnumRef.isUnknownType()).isFalse();

    // Negative controls: genuine 1-hop self-typedef and self-enum cycles MUST still emit
    // `Cycle detected in inheritance chain of type ...` and resolve to UnknownType.
    NamedType selfNt;
    NamedType selfEnumNt;
    try (JSTypeResolver.Closer closer = reg.getResolver().openForDefinition()) {
      selfNt =
          NamedType.builder(reg, "SelfAlias")
              .setScope(emptyScope())
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setErrorReportingLocation("cycle.js", 1, 0)
              .build();
      reg.declareType(null, "SelfAlias", selfNt);

      selfEnumNt =
          NamedType.builder(reg, "SelfEnum")
              .setScope(emptyScope())
              .setResolutionKind(ResolutionKind.TYPE_NAME)
              .setErrorReportingLocation("cycle.js", 2, 0)
              .build();
      EnumType selfEnum =
          EnumType.builder(reg).setName("SelfEnum").setElementType(selfEnumNt).build();
      reg.declareType(null, "SelfEnum", selfEnum.getElementsType());
    }

    errorReporter.expectAllWarnings(
        "Cycle detected in inheritance chain of type SelfAlias",
        "Cycle detected in inheritance chain of type SelfEnum");
    errorReporter.verifyHasEncounteredAllWarningsAndErrors();
    assertThat(selfNt.isUnknownType()).isTrue();
    assertThat(selfEnumNt.isUnknownType()).isTrue();
  }

  @Test
  public void testBrokenImplicitPrototypeCycleDoesNotPoisonSubsequentNamedTypes() {
    FunctionType structureCtor;
    FunctionType structureViewCtor;
    NamedType extendsSelf;
    NamedType refStructure;
    NamedType refStructureView;
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      structureCtor = FunctionType.builder(registry).forConstructor().withName("Structure").build();
      structureViewCtor =
          FunctionType.builder(registry).forConstructor().withName("StructureView").build();
      StaticTypedScope scope =
          new MapBasedScope(
              ImmutableMap.of(
                  "Structure", structureCtor,
                  "StructureView", structureViewCtor));

      extendsSelf = namedTypeBuilder("Structure").setScope(scope).build();
      ((PrototypeObjectType) structureCtor.getPrototype()).setImplicitPrototype(extendsSelf);
      ((PrototypeObjectType) structureViewCtor.getPrototype())
          .setImplicitPrototype(structureCtor.getPrototype());

      // Downstream NamedTypes referencing Structure and its subclass resolve after extendsSelf.
      refStructure = namedTypeBuilder("Structure").setScope(scope).build();
      refStructureView = namedTypeBuilder("StructureView").setScope(scope).build();
    }

    // Only extendsSelf should report a cycle and collapse to UNKNOWN_TYPE.
    errorReporter.expectAllWarnings("Cycle detected in inheritance chain of type Structure");
    errorReporter.verifyHasEncounteredAllWarningsAndErrors();
    assertThat(extendsSelf.getReferencedType()).isSameInstanceAs(UNKNOWN_TYPE);
    assertThat(refStructure.getReferencedType()).isSameInstanceAs(structureCtor.getInstanceType());
    assertThat(refStructureView.getReferencedType())
        .isSameInstanceAs(structureViewCtor.getInstanceType());
  }

  @Test
  public void testGetBangType_preservesTypeofWrapperForAnonymousObjectLiteral() {
    ObjectType litNs = registry.createAnonymousObjectType(null);
    litNs.defineDeclaredProperty("x", NUMBER_TYPE, null);
    StaticTypedScope scope = new MapBasedScope(ImmutableMap.of("ns", litNs));

    NamedType typeofNs;
    try (JSTypeResolver.Closer closer = this.registry.getResolver().openForDefinition()) {
      typeofNs =
          NamedType.builder(registry, "typeof ns")
              .setResolutionKind(ResolutionKind.TYPEOF)
              .setScope(scope)
              .build();
    }

    JSType bangType = typeofNs.getBangType();
    assertThat(bangType).isNotSameInstanceAs(litNs);
    NamedType bangNamed = bangType.toMaybeNamedType();
    assertThat(bangNamed).isNotNull();
    assertThat(bangNamed.getReferenceName()).isEqualTo("typeof ns");
    assertThat(bangNamed.getReferencedType()).isSameInstanceAs(litNs);
  }

  private static StaticTypedScope createModuleScope(
      Node root, @Nullable StaticTypedScope parent, ImmutableSet<String> ownNames) {
    return new AbstractStaticScope() {
      @Override
      public Node getRootNode() {
        return root;
      }

      @Override
      public @Nullable StaticTypedScope getParentScope() {
        return parent;
      }

      @Override
      public @Nullable StaticTypedSlot getSlot(String name) {
        if (ownNames.contains(name)) {
          return new SimpleSlot(name, null, false);
        }
        return parent != null ? parent.getSlot(name) : null;
      }

      @Override
      public @Nullable StaticTypedSlot getOwnSlot(String name) {
        return ownNames.contains(name) ? new SimpleSlot(name, null, false) : null;
      }

      @Override
      public @Nullable StaticScope getTopmostScopeOfEventualDeclaration(String name) {
        if (ownNames.contains(name)) {
          return this;
        }
        return parent != null ? parent.getTopmostScopeOfEventualDeclaration(name) : null;
      }
    };
  }
}
