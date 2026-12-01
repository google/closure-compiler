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
import static java.util.Arrays.stream;

import com.google.common.collect.ImmutableList;
import com.google.javascript.jscomp.Compiler;
import com.google.javascript.jscomp.CompilerOptions;
import com.google.javascript.jscomp.TypeCheck;
import com.google.javascript.jscomp.type.ClosureReverseAbstractInterpreter;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.jstype.JSType;
import java.util.Arrays;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class SerializeTypesToPointersTest {

  private Compiler compiler;
  private StringPool.Builder stringPoolBuilder;

  @Before
  public void setUp() {
    CompilerOptions options = new CompilerOptions();
    options.setCheckTypes(true);
    compiler = new Compiler();
    compiler.initOptions(options);
    stringPoolBuilder = StringPool.builder();
  }

  @Test
  public void outputsTypePointerForClass() {
    Node src = parseAndTypecheckFiles("class Foo {}");
    JSType fooCtorType = getGlobalType("Foo").toObjectType().getConstructor();

    SerializeTypesToPointers serializer =
        SerializeTypesToPointers.create(
            compiler,
            stringPoolBuilder,
            SerializationOptions.builder().setIncludeDebugInfo(true).build());
    serializer.gatherTypesOnAst(src);

    assertThat(serializer.getTypePointersByJstype().get(fooCtorType)).isNotNull();

    int fooCtorPointer = serializer.getTypePointersByJstype().get(fooCtorType);
    assertThat(
            serializer
                .getTypePool()
                .getType(TypePointers.trimOffset(fooCtorPointer))
                .getObject()
                .getMarkedConstructor())
        .isTrue();
  }

  @Test
  public void serializesPropertiesReferencedInSources() {
    Node src = parseAndTypecheckFiles("class Foo { serializeMe() {} } Foo.prototype;");
    JSType fooPrototypeType = getGlobalType("Foo").toObjectType().getImplicitPrototype();

    SerializeTypesToPointers serializer =
        SerializeTypesToPointers.create(
            compiler,
            stringPoolBuilder,
            SerializationOptions.builder().setIncludeDebugInfo(true).build());
    serializer.gatherTypesOnAst(src);

    assertThat(serializer.getTypePointersByJstype().get(fooPrototypeType)).isNotNull();
    int fooPrototypePointer = serializer.getTypePointersByJstype().get(fooPrototypeType);
    assertThat(
            serializer
                .getTypePool()
                .getType(TypePointers.trimOffset(fooPrototypePointer))
                .getObject()
                .getOwnPropertyList())
        .isEqualTo(findAllInStringPool("serializeMe"));
  }

  @Test
  public void doesNotSerializePropertiesOnlyReferencedInTypeSummary() {
    Node root =
        parseAndTypecheckFiles(
            "/** @typeSummary */ class Foo { serializeMe() {} andMe() {} doNotSerializeMe() {} }",
            "new Foo().serializeMe(); const otherObj = {andMe: 0}; Foo.prototype;");
    JSType fooPrototypeType = getGlobalType("Foo").toObjectType().getImplicitPrototype();

    SerializeTypesToPointers serializer =
        SerializeTypesToPointers.create(
            compiler,
            stringPoolBuilder,
            SerializationOptions.builder().setIncludeDebugInfo(true).build());
    serializer.gatherTypesOnAst(root);

    assertThat(serializer.getTypePointersByJstype().get(fooPrototypeType)).isNotNull();
    int fooPrototypePointer = serializer.getTypePointersByJstype().get(fooPrototypeType);
    assertThat(
            serializer
                .getTypePool()
                .getType(TypePointers.trimOffset(fooPrototypePointer))
                .getObject()
                .getOwnPropertyList())
        .isEqualTo(findAllInStringPool("andMe", "serializeMe"));
  }

  @Test
  public void serializePropertiesInNonTypeSummaryExterns() {
    Node root =
        parseAndTypecheckFiles(
            "/** @typeSummary @externs */ class Foo { serializeMe() {} doNotSerializeMe() {} }",
            """
            /** @externs */
            class Bar { serializeMe() {} }
            /** @type {string} */
            Foo.prototype.andMe;
            """);
    JSType fooPrototypeType = getGlobalType("Foo").toObjectType().getImplicitPrototype();

    SerializeTypesToPointers serializer =
        SerializeTypesToPointers.create(
            compiler,
            stringPoolBuilder,
            SerializationOptions.builder().setIncludeDebugInfo(true).build());
    serializer.gatherTypesOnAst(root);

    assertThat(serializer.getTypePointersByJstype().get(fooPrototypeType)).isNotNull();
    int fooPrototypePointer = serializer.getTypePointersByJstype().get(fooPrototypeType);
    assertThat(
            serializer
                .getTypePool()
                .getType(TypePointers.trimOffset(fooPrototypePointer))
                .getObject()
                .getOwnPropertyList())
        .isEqualTo(findAllInStringPool("andMe", "serializeMe"));
  }

  @Test
  public void serializesBackInferredAnonymousConstructorWithPrototypePropertyUuid() {
    Node src =
        parseAndTypecheckFiles(
            """
            /** @param {(undefined|function(new:?))=} ctor */
            function takeCtor(ctor) {}
            takeCtor(() => {});
            """);

    SerializeTypesToPointers serializer =
        SerializeTypesToPointers.create(
            compiler,
            stringPoolBuilder,
            SerializationOptions.builder().setIncludeDebugInfo(true).build());
    serializer.gatherTypesOnAst(src);

    // JSTypeColorIdHasher hashes anonymous ObjectTypes using FarmHash64 over
    // Marker.HAS_INSTANCE_TYPE plus each own property name. Because "prototype" is not referenced
    // in the AST, it is omitted from ObjectTypeProto.ownProperties, so verifying the hashed
    // ColorId UUID distinguishes a back-inferred constructor that materialized "prototype"
    // (HAS_INSTANCE_TYPE + "prototype") from one that did not (HAS_INSTANCE_TYPE alone).
    byte[] expectedUuid =
        new byte[] {
          (byte) 0xfb,
          (byte) 0x97,
          (byte) 0x71,
          (byte) 0x18,
          (byte) 0xaa,
          (byte) 0x32,
          (byte) 0x68,
          (byte) 0x22,
        };
    byte[] missingPrototypeUuid =
        new byte[] {
          (byte) 0xce,
          (byte) 0x4a,
          (byte) 0x16,
          (byte) 0x5a,
          (byte) 0xdb,
          (byte) 0x92,
          (byte) 0xfe,
          (byte) 0x1d,
        };

    boolean hasCtorWithPrototypeUuid = false;
    boolean hasMissingPrototypeUuid = false;
    for (TypeProto typeProto : serializer.getTypePool().getTypeList()) {
      if (!typeProto.hasObject()) {
        continue;
      }
      ObjectTypeProto obj = typeProto.getObject();
      byte[] uuid = obj.getUuid().toByteArray();
      if (obj.getInstanceTypeCount() > 0 && Arrays.equals(uuid, expectedUuid)) {
        hasCtorWithPrototypeUuid = true;
      }
      if (Arrays.equals(uuid, missingPrototypeUuid)) {
        hasMissingPrototypeUuid = true;
      }
    }
    assertThat(hasCtorWithPrototypeUuid).isTrue();
    assertThat(hasMissingPrototypeUuid).isFalse();
  }

  JSType getGlobalType(String typeName) {
    return compiler.getTypeRegistry().getGlobalType(typeName);
  }

  private Node parseAndTypecheckFiles(String... files) {
    Node root = IR.root();
    int index = 0;
    for (String file : files) {
      root.addChildToBack(compiler.parseSyntheticCode("test_" + index++, file));
    }
    assertThat(compiler.getErrors()).isEmpty();
    IR.root(/* externs */ IR.root(), /* js */ root); // make this a valid AST
    new TypeCheck(
            compiler,
            new ClosureReverseAbstractInterpreter(compiler.getTypeRegistry()),
            compiler.getTypeRegistry())
        .processForTesting(null, root);
    return root;
  }

  private int findInStringPool(String str) {
    return this.stringPoolBuilder.put(str);
  }

  private ImmutableList<Integer> findAllInStringPool(String... str) {
    return stream(str).map(this::findInStringPool).collect(toImmutableList());
  }
}
