/*
 * Copyright 2021 The Closure Compiler Authors.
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

package com.google.javascript.jscomp.serialization;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.extensions.proto.ProtoTruth.assertThat;
import static com.google.javascript.jscomp.serialization.TypePointers.isAxiomatic;
import static com.google.javascript.jscomp.serialization.TypePointers.trimOffset;

import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.javascript.jscomp.Compiler;
import com.google.javascript.jscomp.CompilerPass;
import com.google.javascript.jscomp.CompilerTestCase;
import com.google.javascript.jscomp.DiagnosticGroups;
import com.google.javascript.jscomp.InvalidatingTypes;
import com.google.javascript.jscomp.NodeTraversal;
import com.google.javascript.jscomp.colors.StandardColors;
import com.google.javascript.jscomp.testing.TestExternsBuilder;
import com.google.javascript.rhino.Node;
import com.google.protobuf.Descriptors.FieldDescriptor;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class JSTypeReconserializerTest extends CompilerTestCase {

  // individual test cases may override this
  private @Nullable ImmutableSet<String> typesToForwardDeclare = null;
  private Predicate<String> shouldSerializeProperty;

  private TypePool typePool;
  private StringPool.Builder stringPoolBuilder;
  private LinkedHashMap<String, Integer> labelToPointer;

  // Proto fields commonly ignored in tests because hardcoding their values is brittle
  private static final FieldDescriptor OBJECT_UUID =
      ObjectTypeProto.getDescriptor().findFieldByName("uuid");
  private static final FieldDescriptor OBJECT_PROPERTIES =
      ObjectTypeProto.getDescriptor().findFieldByName("own_property");
  private static final FieldDescriptor OBJECT_REQUIRED_PROPERTIES =
      ObjectTypeProto.getDescriptor().findFieldByName("required_property");
  private static final FieldDescriptor IS_INVALIDATING =
      ObjectTypeProto.getDescriptor().findFieldByName("is_invalidating");

  private static final ImmutableList<FieldDescriptor> BRITTLE_TYPE_FIELDS =
      ImmutableList.of(OBJECT_UUID, OBJECT_PROPERTIES, OBJECT_REQUIRED_PROPERTIES);

  @Override
  @Before
  public void setUp() throws Exception {
    super.setUp();
    enableTypeCheck();
    this.typesToForwardDeclare = ImmutableSet.of();
    this.shouldSerializeProperty = (propertyName) -> true;
    enableSourceInformationAnnotator();
  }

  @Override
  protected CompilerPass getProcessor(Compiler compiler) {
    this.stringPoolBuilder = StringPool.builder();
    this.labelToPointer = new LinkedHashMap<>();

    return (externs, root) -> {
      JSTypeReconserializer serializer =
          JSTypeReconserializer.create(
              compiler.getTypeRegistry(),
              new InvalidatingTypes.Builder(compiler.getTypeRegistry())
                  .addAllTypeMismatches(compiler.getTypeMismatches())
                  .build(),
              this.stringPoolBuilder,
              this.shouldSerializeProperty,
              SerializationOptions.builder()
                  .setIncludeDebugInfo(true)
                  .setRunValidation(true)
                  .build());

      NodeTraversal.traverseRoots(
          compiler,
          new NodeTraversal.AbstractPostOrderCallback() {
            @Override
            public void visit(NodeTraversal t, Node n, Node parent) {
              if (n.getJSType() != null) {
                int pointer = serializer.serializeType(n.getJSType());

                if (n.getParent().isExprResult() && n.getGrandparent().isLabel()) {
                  String labelName = n.getParent().getPrevious().getString();
                  labelToPointer.put(labelName, pointer);
                }
              }
            }
          },
          externs,
          root);

      this.typePool = serializer.generateTypePool();
    };
  }

  @Override
  protected Compiler createCompiler() {
    Compiler compiler = super.createCompiler();
    for (String typeName : typesToForwardDeclare) {
      compiler.forwardDeclareType(typeName);
    }
    return compiler;
  }

  @Test
  public void testNativeTypesAreNotSerialized() {
    assertThat(compileToTypes("const /** bigint */ x = 1n;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
    assertThat(compileToTypes("const /** boolean */ x = false;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
    assertThat(compileToTypes("const /** number */ x = 5;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
    assertThat(compileToTypes("const /** string */ x = '';"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
    assertThat(compileToTypes("const /** symbol */ x = Symbol('x');"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
    assertThat(compileToTypes("const /** null */ x = null;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
    assertThat(compileToTypes("const /** undefined */ x = void 0;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
    assertThat(compileToTypes("const /** ? */ x = /** @type {?} */ (0);"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
    assertThat(compileToTypes("const /** * */ x = /** @type {?} */ (0);"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
  }

  @Test
  public void testNativeTypes_serializesFunctionToTopFunction() {
    var unused =
        compileToTypePool(
            "function foo() {} /** @type {!Function} */ var goo; FOO: foo; GOO: goo;");
    int fooPointer = pointerForLabel("FOO");
    int gooPointer = pointerForLabel("GOO");
    assertThat(isAxiomatic(fooPointer)).isTrue();
    assertThat(isAxiomatic(gooPointer)).isTrue();
    assertThat(TypePointers.OFFSET_TO_AXIOMATIC_COLOR.get(fooPointer))
        .isEqualTo(StandardColors.TOP_FUNCTION);
    assertThat(TypePointers.OFFSET_TO_AXIOMATIC_COLOR.get(gooPointer))
        .isEqualTo(StandardColors.TOP_FUNCTION);
  }

  @Test
  public void testNativeTypes_serializesGbigint() {
    var unused =
        compileToTypePool(
            "/** @interface */ function gbigint() {} /** @type {!gbigint} */ var gb; GB: gb;");
    int gbPointer = pointerForLabel("GB");
    assertThat(isAxiomatic(gbPointer)).isTrue();
    assertThat(TypePointers.OFFSET_TO_AXIOMATIC_COLOR.get(gbPointer))
        .isEqualTo(StandardColors.GBIGINT);
  }

  @Test
  public void testObjectTypeSerializationFormat() {
    List<TypeProto> typePool =
        compileToTypes(
            """
            class Foo { m() {} }
            new Foo().m();

            FOO: new Foo();
            FOO_PROTOTYPE: Foo.prototype;
            """);

    assertThat(typePool)
        .ignoringFieldDescriptors(OBJECT_UUID)
        .containsAtLeast(
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder()
                        .addPrototype(pointerForLabel("FOO_PROTOTYPE"))
                        .addInstanceType(pointerForLabel("FOO"))
                        .setMarkedConstructor(true)
                        .addOwnProperty(findInStringPool("prototype")))
                .build(),
            TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build(),
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder()
                        .addOwnProperty(findInStringPool("constructor"))
                        .addOwnProperty(findInStringPool("m")))
                .build(),
            TypeProto.newBuilder()
                .setObject(ObjectTypeProto.newBuilder().setIsInvalidating(true))
                .build());
  }

  @Test
  public void testObjectTypeSerializationFormat_canAvoidSerializingProperty() {
    ImmutableSet<String> propertiesToSerialize = ImmutableSet.of("constructor", "serializeMe");
    this.shouldSerializeProperty = propertiesToSerialize::contains;

    List<TypeProto> typePool =
        compileToTypes(
            """
            class Foo {
              serializeMe() {}
              doNotSerializeMe() {}
            }
            new Foo().serializeMe();
            new Foo().doNotSerializeMe();
            """);

    assertThat(typePool)
        .ignoringFieldDescriptors(OBJECT_UUID)
        .contains(
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder()
                        .addOwnProperty(findInStringPool("constructor"))
                        .addOwnProperty(findInStringPool("serializeMe")))
                // the "doNotSerializeMe" property is not present
                .build());
  }

  @Test
  public void testDisambiguationEdges_pointFromInstanceToPrototype() {
    TypePool typePool = compileToTypePool("class Foo { m() {} } new Foo().m(); FOO: new Foo();");

    assertThat(getNonPrimitiveSupertypesFor(typePool, "FOO"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .contains(TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build());
  }

  @Test
  public void testDisambiguationEdges_pointFromInterfaceToPrototype() {
    TypePool typePool =
        compileToTypePool(
            """
            /** @interface */ class IFoo { m() {} }
            let /** !IFoo */ x;
            IFOO: x;
            """);

    assertThat(getNonPrimitiveSupertypesFor(typePool, "IFOO"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .contains(TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build());
  }

  @Test
  public void testDisambiguationEdges_pointFromInstanceToInterface() {
    TypePool typePool =
        compileToTypePool(
            """
            /** @interface */ class IFoo {}
            /** @implements {IFoo} */ class Foo {}
            FOO: new Foo();
            """);

    assertThat(getNonPrimitiveSupertypesFor(typePool, "FOO"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .ignoringFieldDescriptors(
            ObjectTypeProto.getDescriptor().findFieldByName("prototype"),
            ObjectTypeProto.getDescriptor().findFieldByName("instance_type"))
        .contains(TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build());
  }

  @Test
  public void testDisambiguationEdges_pointFromSubctorToSuperctor() {
    TypePool typePool = compileToTypePool("class Foo {} class Bar extends Foo {} BAR_CTOR: Bar;");

    assertThat(getNonPrimitiveSupertypesFor(typePool, "BAR_CTOR"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .ignoringFieldDescriptors(
            ObjectTypeProto.getDescriptor().findFieldByName("prototype"),
            ObjectTypeProto.getDescriptor().findFieldByName("instance_type"))
        .containsExactly(
            TypeProto.newBuilder()
                .setObject(ObjectTypeProto.newBuilder().setMarkedConstructor(true))
                .build());
  }

  @Test
  public void testDisambiguationEdges_dont_pointFromPrototypeToInstance() {
    TypePool typePool =
        compileToTypePool("class Foo { m() {} } new Foo().m(); FOO_PROTOTYPE: Foo.prototype;");

    assertThat(getNonPrimitiveSupertypesFor(typePool, "FOO_PROTOTYPE")).isEmpty();
  }

  @Test
  public void testMultipleAnonymousTypesDoesntCrash() {
    compileToTypes("(() => 5); (() => 'str');");
  }

  @Test
  public void testUnion_proxyLikeTypes_dontPreventUnionCollapsing() {
    List<TypeProto> typePool =
        compileToTypes(
            """
            /** @enum {boolean|number} */
            const Foo = {};
            /** @enum {string|number|!Foo} */
            const Bar = {};

            let /** symbol|!Bar|string */ x;
            """);

    ImmutableList<UnionTypeProto> unionsContainingUnions =
        typePool.stream()
            .filter(TypeProto::hasUnion)
            .map(TypeProto::getUnion)
            .filter(
                (u) ->
                    u.getUnionMemberList().stream()
                        .filter((p) -> !isAxiomatic(p))
                        .anyMatch((e) -> typePool.get(trimOffset(e)).hasUnion()))
            .collect(toImmutableList());
    assertThat(unionsContainingUnions).isEmpty();

    assertThat(typePool)
        .contains(
            TypeProto.newBuilder()
                .setUnion(
                    UnionTypeProto.newBuilder()
                        .addUnionMember(PrimitiveType.BOOLEAN_TYPE.getNumber())
                        .addUnionMember(PrimitiveType.STRING_TYPE.getNumber())
                        .addUnionMember(PrimitiveType.NUMBER_TYPE.getNumber())
                        .addUnionMember(PrimitiveType.SYMBOL_TYPE.getNumber())
                        .build())
                .build());
  }

  @Test
  public void testSerializedInstanceTypeHasClassName() {
    assertThat(compileToTypes("/** @constructor */ function Foo() {} new Foo;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .contains(TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build());
  }

  @Test
  public void testEnumElementSerializesToPrimitive() {
    // Serialize E but treat E.A as a number
    assertThat(compileToTypes("/** @enum {number} */ const E = {A: 0, B: 1}; E.A;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .contains(
            TypeProto.newBuilder()
                .setObject(ObjectTypeProto.newBuilder().setPropertiesKeepOriginalName(true))
                .build());
  }

  @Test
  public void testBoxableScalarTypesKeepOriginalName() {
    // Serialize E but treat E.A as a number
    assertThat(compileToTypes("/** @enum {number} */ const E = {A: 0, B: 1}; E.A;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .contains(
            TypeProto.newBuilder()
                .setObject(ObjectTypeProto.newBuilder().setPropertiesKeepOriginalName(true))
                .build());
  }

  @Test
  public void marksClosureAssertions() {
    assertThat(
            compileToTypes(
                """
                /** @closurePrimitive {asserts.truthy} */
                function assert(x) { if (!x) { throw new Error(); }}

                /** @closurePrimitive {asserts.fail} */
                function fail() { throw new Error(); }
                """))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsAtLeast(
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder().setClosureAssert(true).setIsInvalidating(true))
                .build(),
            TypeProto.newBuilder()
                .setObject(
                    // ClosurePrimitive.ASSERTS_FAIL is not a removable Closure assertion
                    ObjectTypeProto.newBuilder().setClosureAssert(false).setIsInvalidating(true))
                .build());
  }

  @Test
  public void testSerializeObjectLiteralTypesAsInvalidating() {
    List<TypeProto> typePool = compileToTypes("const /** {x: string} */ obj = {x: ''};");
    assertThat(typePool)
        .ignoringFieldDescriptors(OBJECT_UUID)
        .contains(
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder()
                        .setIsInvalidating(true)
                        .addOwnProperty(findInStringPool("x"))
                        .addRequiredProperty(findInStringPool("x")))
                .build());
  }

  @Test
  public void serializesRequiredPropertiesOfRecordTypes() {
    TypePool typePool =
        compileToTypePool(
            """
            /** @param {{x: string, y: (number|undefined), z: ?}} r */
            function f(r) {
              REC: r;
            }
            """);

    // `y` is optional because its type includes undefined.
    assertThat(getRequiredPropertiesForLabel(typePool, "REC"))
        .containsExactly(findInStringPool("x"), findInStringPool("z"));
  }

  @Test
  public void serializesRequiredPropertiesOfObjectLiterals() {
    TypePool typePool = compileToTypePool("LIT: ({a: 0, b: undefined});");

    assertThat(getRequiredPropertiesForLabel(typePool, "LIT"))
        .containsExactly(findInStringPool("a"));
  }

  @Test
  public void serializesRequiredPropertiesOfStructuralInterfaces() {
    TypePool typePool =
        compileToTypePool(
            """
            /** @record */
            function Base() {}
            /** @type {string} */
            Base.prototype.a;

            /** @record @extends {Base} */
            function Rec() {}
            /** @type {number} */
            Rec.prototype.b;
            /** @type {(number|undefined)} */
            Rec.prototype.c;

            let /** !Rec */ rec;
            REC: rec;
            REC_PROTOTYPE: Rec.prototype;
            """);

    assertThat(getRequiredPropertiesForLabel(typePool, "REC"))
        .containsExactly(findInStringPool("a"), findInStringPool("b"));
    assertThat(getRequiredPropertiesForLabel(typePool, "REC_PROTOTYPE"))
        .containsExactly(findInStringPool("a"), findInStringPool("b"));
  }

  @Test
  public void doesNotSerializeRequiredPropertiesOfNominalTypes() {
    TypePool typePool =
        compileToTypePool(
            """
            /** @interface */
            function Iface() {}
            /** @type {string} */
            Iface.prototype.a;

            class Foo {
              constructor() {
                /** @type {string} */
                this.b = '';
              }
            }

            let /** !Iface */ iface;
            IFACE: iface;
            FOO: new Foo();
            """);

    assertThat(getRequiredPropertiesForLabel(typePool, "IFACE")).isEmpty();
    assertThat(getRequiredPropertiesForLabel(typePool, "FOO")).isEmpty();
  }

  private List<Integer> getRequiredPropertiesForLabel(TypePool typePool, String label) {
    return typePool.getType(trimOffset(pointerForLabel(label))).getObject().getRequiredPropertyList();
  }

  @Test
  public void serializesTemplateTypesAsUnknown() {
    List<TypeProto> typePool =
        compileToTypes(
            """
            /** @interface @template T */
            class Foo {
            // Add in this reference to `T` so that it is seen by the serializer.
              constructor() { /** @type {T} */ this.x; }
            }

            /** @type {!Foo<string>} */ let foo;
            FOO: foo;
            FOO_PROTOTYPE: Foo.prototype;
            """);
    assertThat(typePool)
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsAtLeast(
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder()
                        .addPrototype(pointerForLabel("FOO_PROTOTYPE"))
                        .addInstanceType(pointerForLabel("FOO")))
                .build(),
            TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build(),
            TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build());
    // Verify no additional objects were serialized to represent the template type: we only have
    // the well-known types and the three TypeProtos tested for above.
    assertThat(typePool).hasSize(nativeObjects().size() + 3);
  }

  @Test
  public void reconcile_literalFunctions_toNativeType() {
    List<TypeProto> output =
        compileToTypes(
            """
            const ns = {};

            ns.f = x => x;
            ns.f.a = 0;

            ns.f = (/** number */ x) => x;
            ns.f.b = 1;

            ns.f = (/** string */ x) => x;
            ns.f.c = 2;
            """);

    assertThat(output)
        .ignoringFieldDescriptors(OBJECT_UUID)
        .ignoringFieldDescriptors(ObjectTypeProto.getDescriptor().findFieldByName("prototype"))
        .containsExactlyElementsIn(
            ImmutableList.<TypeProto>builder()
                .addAll(nativeObjects())
                .add(
                    TypeProto.newBuilder()
                        .setObject(
                            ObjectTypeProto.newBuilder()
                                .setIsInvalidating(true)
                                .addOwnProperty(findInStringPool("f"))
                                .addRequiredProperty(findInStringPool("f")))
                        .build())
                .build());
  }

  @Test
  public void discards_differentTemplatizationsOfSameRawType() {
    List<TypeProto> typePool =
        compileToTypes(
            """
            /** @interface @template T */
            class Foo {}
            var /** !Foo<string> */ fooString;
            var /** !Foo<number> */ fooNumber;

            FOO: fooString;
            FOO_PROTOTYPE: Foo.prototype;
            """);

    assertThat(typePool)
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsAtLeast(
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder()
                        .addPrototype(pointerForLabel("FOO_PROTOTYPE"))
                        .addInstanceType(pointerForLabel("FOO")))
                .build(),
            TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build(),
            TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build());
  }

  @Test
  public void doesntCrashOnFunctionWithNonObjectThisType() {
    List<TypeProto> typePool =
        compileToTypes(
            """
            var /** function(new: AllType) */ x = function() {};
            /** @typedef {*} */ let AllType;
            """);

    assertThat(typePool)
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .contains(
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder()
                        .setIsInvalidating(true)
                        .addPrototype(PrimitiveType.UNKNOWN_TYPE.getNumber())
                        .addInstanceType(PrimitiveType.UNKNOWN_TYPE.getNumber())
                        .setMarkedConstructor(true)
                        .build())
                .build());
  }

  @Test
  public void supertypeListForInterface_includesIllegalExtendedTypes() {
    String source =
        """
        class Foo {}
        /** @interface */
        class Bar {}
        /** @typedef {{x: string}} */
        let RecordType;
        /** @interface
        // [JSC_CONFLICTING_EXTENDS_TYPE]: interfaces can only extend interfaces
         * @extends {Foo}
         * @extends {Bar}
         * @extends {RecordType}
         * @suppress {checkTypes}
        */
        class Baz {}

        let /** !Baz */ baz;
        BAZ: baz;
        """;
    TypePool typePool = compileToTypePool(source);

    assertThat(getNonPrimitiveSupertypesFor(typePool, "BAZ"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactly(
            TypeProto.newBuilder()
                .setObject(ObjectTypeProto.newBuilder().setIsInvalidating(true))
                .build(),
            TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build(),
            TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build(),
            TypeProto.newBuilder().setObject(ObjectTypeProto.getDefaultInstance()).build());
  }

  @Test
  public void doesntSerializeNullOrUndefinedUnion() {
    assertThat(compileToTypes("var /** null|undefined */ x;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
  }

  @Test
  public void doesntSerializeForwardDeclaredType() {
    this.typesToForwardDeclare = ImmutableSet.of("forward.declared.TypeProto");
    assertThat(compileToTypes("var /** !forward.declared.TypeProto */ x;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
  }

  @Test
  public void doesntSerializeMissingType() {
    ignoreWarnings(DiagnosticGroups.CHECK_TYPES);
    assertThat(compileToTypes("var /** !missing.TypeProto */ x;"))
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .containsExactlyElementsIn(nativeObjects());
  }

  @Test
  public void serializesSourceOfSyntheticCodeDoesntCrash() throws IOException {
    ensureLibraryInjected("base");
    compileToTypePool(new TestExternsBuilder().addMath().addObject().build(), "let s = 'hello';");
  }

  @Test
  public void reconcile_setInstanceColors() {
    // When
    List<TypeProto> typePool =
        compileToTypes(
            """
            class Foo { }
            class Bar { }

            let /** function(new:Foo) */ x;
            let /** function(new:Bar) */ y;

            FOO: new Foo();
            BAR: new Bar();
            """);

    // Then
    assertThat(typePool)
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .ignoringFieldDescriptors(IS_INVALIDATING)
        .contains(
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder()
                        .setMarkedConstructor(true)
                        .addInstanceType(pointerForLabel("FOO"))
                        .addInstanceType(pointerForLabel("BAR"))
                        .addPrototype(PrimitiveType.UNKNOWN_TYPE.getNumber()))
                .build());
  }

  @Test
  public void reconcile_addPrototypes_noActualTestcase() {
    // TODO(b/185519307): Come up with a situation where this can happen.
  }

  @Test
  public void reconcile_setOwnProperties() {
    // When
    List<TypeProto> typePool =
        compileToTypes(
            """
            var Foo = class { a() { } }
            Foo = class { b() { } }
            """);

    // Then
    assertThat(typePool)
        .ignoringFieldDescriptors(OBJECT_UUID)
        .contains(
            TypeProto.newBuilder()
                .setObject(
                    ObjectTypeProto.newBuilder()
                        .addOwnProperty(findInStringPool("a"))
                        .addOwnProperty(findInStringPool("b"))
                        .addOwnProperty(findInStringPool("constructor")))
                .build());
  }

  @Test
  public void reconcile_setClosureAssert() {
    // When
    List<TypeProto> typePool =
        compileToTypes(
            """
            var /** ? */ assertFoo;

            assertFoo = function(/** ? */ a) { }

            /** @closurePrimitive {asserts.truthy} */
            assertFoo = function(/** ? */ a) { }

            assertFoo = function(/** ? */ a) { }
            """);

    // Then
    assertThat(typePool)
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .ignoringFieldDescriptors(IS_INVALIDATING)
        .contains(
            TypeProto.newBuilder()
                .setObject(ObjectTypeProto.newBuilder().setClosureAssert(true))
                .build());
  }

  @Test
  public void reconcile_setConstructor_noActualTestcase() {
    // TODO(b/185519307): Come up with a situation where this can happen.
    // Being a constructor is part of the ColorId
  }

  @Test
  public void reconcile_setInvalidating() {
    // When
    List<TypeProto> typePool =
        compileToTypes(
            """
            var /** ? */ Foo;

            Foo = function() { };

            Foo = class { };
            """);

    // Then
    assertThat(typePool)
        .ignoringFieldDescriptors(BRITTLE_TYPE_FIELDS)
        .contains(
            TypeProto.newBuilder()
                .setObject(ObjectTypeProto.newBuilder().setIsInvalidating(true))
                .build());
  }

  @Test
  public void reconcile_setPropertiesKeepOriginalName_noActualTestcase() {
    // TODO(b/185519307): Come up with a situation where this can happen.
    // Enum types have a unique reference names format which is part of the ColorId
  }

  @Test
  public void debugInfo_mismatchLocations() {
    TypePool typePool =
        compileToTypePool(
            """
            class A { }
            class B { }
            class C { }

            /**
             * @suppress {checkTypes}
             * @type {(!A|!B)}
             */
            const x = new C();

            A_CTOR: A;
            B_CTOR: B;
            C_CTOR: C;
            """);

    ObjectTypeProto aCtor =
        this.typePool.getType(trimOffset(pointerForLabel("A_CTOR"))).getObject();
    ObjectTypeProto bCtor =
        this.typePool.getType(trimOffset(pointerForLabel("B_CTOR"))).getObject();
    ObjectTypeProto cCtor =
        this.typePool.getType(trimOffset(pointerForLabel("C_CTOR"))).getObject();

    assertThat(typePool.getDebugInfo().getMismatchList())
        .contains(
            TypePool.DebugInfo.Mismatch.newBuilder()
                .setSourceRef("testcode:9:10")
                .addInvolvedColor(pointerForLabel("A_CTOR"))
                .addInvolvedColor(aCtor.getInstanceTypeList().get(0))
                .addInvolvedColor(aCtor.getPrototypeList().get(0))
                .addInvolvedColor(pointerForLabel("B_CTOR"))
                .addInvolvedColor(bCtor.getInstanceTypeList().get(0))
                .addInvolvedColor(bCtor.getPrototypeList().get(0))
                .addInvolvedColor(pointerForLabel("C_CTOR"))
                .addInvolvedColor(cCtor.getInstanceTypeList().get(0))
                .addInvolvedColor(cCtor.getPrototypeList().get(0))
                .build());
  }

  @Test
  public void testLazyPrototypeMaterializedAfterHasherInitAndForwardExtends() {
    String externs =
        DEFAULT_EXTERNS
            + """

            /** @constructor @extends {SVGGradientElement} */
            function SVGLinearGradientElement() {}
            /** @const {number} */
            SVGLinearGradientElement.SVG_SPREADMETHOD_PAD;
            /** @constructor */
            function SVGGradientElement() {}
            """;
    TypePool typePool = compileToTypePool(externs, "CTOR: SVGLinearGradientElement;\n");
    ObjectTypeProto ctor = typePool.getType(trimOffset(pointerForLabel("CTOR"))).getObject();
    assertThat(ctor.getMarkedConstructor()).isTrue();
    assertThat(ctor.getPrototypeCount()).isEqualTo(1);
    assertThat(isAxiomatic(ctor.getPrototype(0))).isFalse();
  }

  @Test
  public void testMultiHopUnknownExtendsPrototypeChainSerializesToUnknown() {
    ignoreWarnings(DiagnosticGroups.CHECK_TYPES);
    var unused =
        compileToTypePool(
            """
            /** @constructor @extends {MissingSuper} */
            function Mid() {}
            /** @constructor @extends {Mid} */
            function Sub() {}
            SUB_PROTO: Sub.prototype;
            """);
    int subProtoPointer = pointerForLabel("SUB_PROTO");
    assertThat(isAxiomatic(subProtoPointer)).isTrue();
    assertThat(TypePointers.OFFSET_TO_AXIOMATIC_COLOR.get(subProtoPointer))
        .isEqualTo(StandardColors.UNKNOWN);
  }

  private List<TypeProto> compileToTypes(String source) {
    return compileToTypePool(source).getTypeList();
  }

  private TypePool compileToTypePool(String source) {
    return compileToTypePool(DEFAULT_EXTERNS, source);
  }

  private TypePool compileToTypePool(String externs, String source) {
    testNoWarning(externs(externs), srcs(source));
    return this.typePool;
  }

  private int findInStringPool(String str) {
    return this.stringPoolBuilder.put(str);
  }

  private int pointerForLabel(String label) {
    Preconditions.checkState(this.labelToPointer.containsKey(label), "Cannot find label %s", label);
    return this.labelToPointer.get(label);
  }

  /** Returns the types that are serialized for every compilation, even given an empty source */
  private ImmutableList<TypeProto> nativeObjects() {
    return ImmutableList.copyOf(compileToTypes(""));
  }

  /** Accepts a label name in source code, and finds its primitive supertypes. */
  private List<TypeProto> getNonPrimitiveSupertypesFor(TypePool typePool, String labelName) {
    ArrayList<TypeProto> supertypes = new ArrayList<>();
    int typeOffset = pointerForLabel(labelName);

    for (SubtypingEdge edge : typePool.getDisambiguationEdgesList()) {
      if (edge.getSubtype() != typeOffset) {
        continue;
      }
      if (isAxiomatic(edge.getSupertype())) {
        continue; // Skip axiomatic supertpyes as they don't have a TypeProto
      }
      supertypes.add(typePool.getType(trimOffset(edge.getSupertype())));
    }
    return supertypes;
  }
}
